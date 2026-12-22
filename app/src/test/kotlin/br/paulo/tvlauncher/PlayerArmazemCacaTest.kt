package br.paulo.tvlauncher

import br.paulo.tvlauncher.player.Canal
import br.paulo.tvlauncher.player.FonteTv
import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.player.Programa
import br.paulo.tvlauncher.telas.ChaveiroDeTeste
import java.io.File
import java.util.concurrent.CountDownLatch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * Caça a defeitos no [PlayerArmazem]:
 * - [PlayerArmazem.definirCapaHome] cortava gênero e sinopse com take() (partindo pares substitutos UTF-16) e lia/gravava
 *   capas_home.json sem trava (filme e série gravados juntos perdiam um dos lados);
 * - [PlayerArmazem.definirUltimoCanal] gravava num temporário fixo ultimo.json.tmp (colisão entre gravações concorrentes)
 *   e [PlayerArmazem.ultimo] cortava nome/programa com take();
 * - [PlayerArmazem.substituirContas] com lista vazia apagava contas.json sem limpar o cache em memória nem travar contas.lock.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class PlayerArmazemCacaTest {
    private val ctx get() = RuntimeEnvironment.getApplication()
    private var instalouChaveiro = false

    @Before fun prepara() {
        instalouChaveiro = java.security.Security.getProvider("AndroidKeyStore") == null
        ChaveiroDeTeste.instalar()
        AppContext.app = ctx
        File(PlayerArmazem.pasta(ctx), "capas_home.json").delete()
        File(PlayerArmazem.pasta(ctx), "ultimo.json").delete()
        File(PlayerArmazem.pasta(ctx), "ultimo.json.tmp").deleteRecursively()
    }

    @After fun limpa() {
        PlayerArmazem.substituirContas(ctx, emptyList())
        File(PlayerArmazem.pasta(ctx), "capas_home.json").delete()
        File(PlayerArmazem.pasta(ctx), "ultimo.json").delete()
        File(PlayerArmazem.pasta(ctx), "ultimo.json.tmp").deleteRecursively()
        if (instalouChaveiro) java.security.Security.removeProvider("AndroidKeyStore")
    }

    @Test fun apagarContaEsqueceOUltimoCanalDelaEMantemODasOutras() {
        val a = PlayerArmazem.adicionar(ctx, "A", FonteTv.TIPO_M3U, "http://a.example/lista.m3u", "", "", "").getOrThrow()
        val b = PlayerArmazem.adicionar(ctx, "B", FonteTv.TIPO_M3U, "http://b.example/lista.m3u", "", "", "").getOrThrow()
        PlayerArmazem.definirUltimoCanal(ctx, Canal(id = "${a.id}:n:canal|", nome = "Canal A", numero = 1, url = "http://a.example/1.ts"))
        PlayerArmazem.marcarSaida(ctx, "${a.id}:n:canal|")
        PlayerArmazem.definirCapaHome(ctx, serie = false, poster = "", cenas = emptyList(),
            ficha = PlayerArmazem.FichaHome(titulo = "Filme de A", chave = "${a.id}:f1"))
        PlayerArmazem.definirCapaHome(ctx, serie = true, poster = "", cenas = emptyList(),
            ficha = PlayerArmazem.FichaHome(titulo = "Série de B", chave = "${b.id}:s1:1:1"))

        assertTrue(PlayerArmazem.apagar(ctx, b.id))
        assertEquals("Canal A", PlayerArmazem.ultimo(ctx)?.nome)   // conta alheia apagada: o que é de A fica
        assertEquals("Filme de A", PlayerArmazem.capaHome(ctx, serie = false).ficha?.titulo)
        assertNull(PlayerArmazem.capaHome(ctx, serie = true).ficha)

        val sobra = File(PlayerArmazem.pasta(ctx), "${a.id}.m3u-canais.json.tmp-0a1b2c3d").apply { writeText("x") }
        assertTrue(PlayerArmazem.apagar(ctx, a.id))
        assertTrue(!sobra.exists())
        assertNull(PlayerArmazem.ultimo(ctx))
        assertNull(PlayerArmazem.ultimoCanal(ctx))
        assertNull(PlayerArmazem.saida(ctx))
        assertNull(PlayerArmazem.capaHome(ctx, serie = false).ficha)
    }

    /** O gancho do LauncherApp: o lembrete do canal que só a conta apagada tinha sai junto. */
    @Test fun apagarContaTiraOLembreteDoCanalDela() {
        val a = PlayerArmazem.adicionar(ctx, "A", FonteTv.TIPO_M3U, "http://a.example/lista.m3u", "", "", "").getOrThrow()
        val daqui = System.currentTimeMillis() + 3_600_000L
        LembretesTv.editar(ctx) { listOf(br.paulo.tvlauncher.alarm.Lembretes.Lembrete("${a.id}:n:canal|", "Canal A", "Jogo", daqui, daqui + 60_000L)) }
        assertTrue(PlayerArmazem.apagar(ctx, a.id))
        assertTrue(LembretesTv.listar(ctx).isEmpty())
    }

    @Test fun capaHomeNaoCortaEmojiAoMeioEmGeneroESinopse() {
        val emoji = "\uD83C\uDFAC" // claquete (par substituto UTF-16: 2 chars)
        val genero = "a".repeat(79) + emoji
        val sinopse = "b".repeat(399) + emoji
        val ficha = PlayerArmazem.FichaHome(titulo = "Filme", genero = genero, sinopse = sinopse, chave = "f1")

        PlayerArmazem.definirCapaHome(ctx, serie = false, poster = "https://ex/p.jpg", cenas = emptyList(), ficha = ficha)
        val lida = PlayerArmazem.capaHome(ctx, serie = false).ficha
        assertNotNull(lida)
        assertEquals("a".repeat(79), lida!!.genero)
        assertEquals("b".repeat(399), lida.sinopse)
    }

    @Test fun ultimoCanalNaoCortaEmojiAoMeioENaoColideNoTemporarioFixo() {
        // Colisão determinística no nome fixo "ultimo.json.tmp": gravarArquivo cria temporário único (createTempFile) e não falha.
        assertTrue(File(PlayerArmazem.pasta(ctx), "ultimo.json.tmp").mkdirs())

        val emoji = "\uD83D\uDCFA" // TV (2 chars UTF-16)
        val nomeComEmoji = "C".repeat(59) + emoji
        val progComEmoji = Programa("g1", 1_000L, 2_000L, "T".repeat(79) + emoji, "D".repeat(239) + emoji)
        val canal = Canal(id = "ch1", nome = nomeComEmoji, numero = 7, url = "http://ex/1")

        PlayerArmazem.definirUltimoCanal(ctx, canal, listOf(progComEmoji))
        val lido = PlayerArmazem.ultimo(ctx)
        assertNotNull("ultimo.json não foi gravado por causa de ultimo.json.tmp", lido)
        assertEquals("ch1", lido!!.id)
        assertEquals("C".repeat(59), lido.nome)
        assertEquals("T".repeat(79), lido.programas.first().titulo)
        assertEquals("D".repeat(239), lido.programas.first().descricao)
    }

    @Test fun capaHomeConcorrenteNaoPerdeFilmeNemSerie() {
        val inicio = CountDownLatch(1)
        val tFilme = Thread {
            inicio.await()
            repeat(40) { i ->
                PlayerArmazem.definirCapaHome(ctx, serie = false, poster = "https://ex/f$i.jpg", cenas = emptyList(),
                    ficha = PlayerArmazem.FichaHome(titulo = "Filme $i", chave = "f$i"))
            }
        }
        val tSerie = Thread {
            inicio.await()
            repeat(40) { i ->
                PlayerArmazem.definirCapaHome(ctx, serie = true, poster = "https://ex/s$i.jpg", cenas = emptyList(),
                    ficha = PlayerArmazem.FichaHome(titulo = "Serie $i", chave = "s$i"))
            }
        }
        tFilme.start(); tSerie.start(); inicio.countDown()
        tFilme.join(); tSerie.join()

        assertEquals("https://ex/f39.jpg", PlayerArmazem.capaHome(ctx, serie = false).poster)
        assertEquals("https://ex/s39.jpg", PlayerArmazem.capaHome(ctx, serie = true).poster)
    }

    @Test fun substituirContasVazioLimpaCacheEmMemoria() {
        val fonte = PlayerArmazem.adicionar(ctx, "Sala", FonteTv.TIPO_XTREAM, "http://ex.local:8080", "u", "p").getOrThrow()
        assertEquals(listOf(fonte.id), PlayerArmazem.fontes(ctx).map { it.id }) // aquece contasLidas

        val arq = PlayerArmazem.arquivoContas(ctx)
        val dataAntes = arq.lastModified()
        val tamAntes = arq.length().toInt()

        assertTrue(PlayerArmazem.substituirContas(ctx, emptyList()))
        assertFalse(arq.exists())

        // Simula outro arquivo ilegível aparecendo com mesma data e tamanho: se contasLidas não foi limpo, devolveria a lista velha.
        arq.writeText("x".repeat(tamAntes))
        arq.setLastModified(dataAntes)
        assertNull("cache contasLidas devolveu conta velha após substituirContas(emptyList())", PlayerArmazem.fontesParaBackup(ctx))
    }
}
