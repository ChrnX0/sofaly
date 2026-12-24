package br.paulo.tvlauncher

import android.app.Activity
import android.content.Context
import android.os.Looper
import android.view.KeyEvent
import br.paulo.tvlauncher.home.IconeMidia
import br.paulo.tvlauncher.panel.Upnp
import br.paulo.tvlauncher.player.AddonsProtocolo
import br.paulo.tvlauncher.player.ContaMidia
import br.paulo.tvlauncher.player.VersoesArquivo
import br.paulo.tvlauncher.telas.RedeDeTeste
import java.lang.reflect.InvocationTargetException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * Caça de 24/12/2026, telas "Na rede" e Add-ons: a contagem do "próximo em N s" seguia depois do OK e tocava por cima da
 * pergunta da versão (ou da lista de fontes); a resposta de um servidor lento abria o vídeo por cima da HOME de quem já
 * tinha saído; e VOLTAR com uma pasta carregando fechava a tela inteira. O servidor do teste só responde quando mandado.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class NextItemOverScreenTest {
    private val soltar = CountDownLatch(1)
    private val pedidos = CountDownLatch(1)

    @After fun fim() { soltar.countDown(); RedeDeTeste.desligar() }

    private fun servidorLento(corpo: String) = RedeDeTeste.ligar { u ->
        if (!u.contains("servidor.exemplo")) null
        else { pedidos.countDown(); soltar.await(20, TimeUnit.SECONDS); corpo }
    }

    // ---------------------------------------------------------------- ajuda (os membros são internal do :ui)

    private fun classe(n: String) = Class.forName("br.paulo.tvlauncher.$n")
    private fun chamar(arquivo: String, nome: String, vararg args: Any?): Any? = try {
        classe(arquivo).declaredMethods.first { it.name == nome && it.parameterCount == args.size }.apply { isAccessible = true }.invoke(null, *args)
    } catch (e: InvocationTargetException) { throw e.targetException }
    private fun criar(n: String, vararg args: Any?): Any =
        classe(n).declaredConstructors.first { it.parameterCount == args.size }.apply { isAccessible = true }.newInstance(*args)
    private fun campo(a: Any, n: String): Any? = a.javaClass.getDeclaredField(n).apply { isAccessible = true }.get(a)
    @Suppress("UNCHECKED_CAST") private fun pilha(a: Activity) = campo(a, "pilha") as ArrayList<Any>

    private fun ocioso() = shadowOf(Looper.getMainLooper()).idle()
    /** Espera a tela receber a resposta (a rede roda em outra thread): até [ms], ou até [pronto]. */
    private fun esperar(ms: Long = 1_500, pronto: () -> Boolean = { false }) {
        val fim = System.nanoTime() + ms * 1_000_000
        while (System.nanoTime() < fim) { ocioso(); if (pronto()) return; Thread.sleep(20) }
    }
    private fun abertos(a: Activity): List<String> =
        generateSequence { shadowOf(a).nextStartedActivity }.mapNotNull { it.component?.className }.toList()
    private fun voltar(a: Activity) {
        a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
        a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK))
        ocioso()
    }

    // ---------------------------------------------------------------- Na rede

    private val conta = ContaMidia("c1", ContaMidia.JELLYFIN, "Casa", "https://servidor.exemplo", token = "t", usuarioId = "u")
    private fun video(versoes: List<VersoesArquivo.Versao> = emptyList()) =
        Upnp.Entrada("ep2", "Episódio 2", false, "jellyfin://c1/ep2", Upnp.Tipo.VIDEO, null, null, versoes)

    /** A tela "Na rede" com uma pasta do Jellyfin aberta e só [e] dentro. */
    private fun naPasta(e: Upnp.Entrada): ActivityController<MidiaRedeActivity> {
        val c = Robolectric.buildActivity(MidiaRedeActivity::class.java).setup()
        ocioso()
        val a = c.get()
        val linha = chamar("MidiaRedeNavegarKt", "linhaEntrada", a, e, null)
        pilha(a) += criar("MidiaRedeActivity\$Nivel", "Pasta", criar("MidiaRedeActivity\$Origem\$Jelly", conta), listOf(linha), 0, emptyMap<Any, Any>())
        abertos(a)
        return c
    }

    @Test fun okNoProximoComVersoesParaAContagem() {
        val e = video(listOf(VersoesArquivo.Versao("4K", "jellyfin://c1/ep2?s=a"), VersoesArquivo.Versao("1080p", "jellyfin://c1/ep2?s=b")))
        val a = naPasta(e).get()
        chamar("MidiaRedeFilaKt", "contar", a, 0, e, e.url!!, 5)
        chamar("MidiaRedeNavegarKt", "abrir", a, 0)
        shadowOf(Looper.getMainLooper()).idleFor(10, TimeUnit.SECONDS)
        assertEquals("com a pergunta da versão aberta nada toca sozinho", emptyList<String>(), abertos(a))
    }

    @Test fun versoesQueChegamDepoisDeSairNaoAbremOVideo() {
        servidorLento("{}")
        val c = naPasta(video())
        chamar("MidiaRedeNavegarKt", "abrir", c.get(), 0)
        assertTrue("perguntou as versões", pedidos.await(10, TimeUnit.SECONDS))
        c.pause().stop()   // HOME
        soltar.countDown(); esperar()
        assertEquals("o vídeo abriu por cima da HOME", emptyList<String>(), abertos(c.get()))
    }

    @Test fun semSairOVideoAbre() {
        servidorLento("{}")
        val a = naPasta(video()).get()
        chamar("MidiaRedeNavegarKt", "abrir", a, 0)
        soltar.countDown()
        val vistos = ArrayList<String>()
        esperar(10_000) { vistos += abertos(a); vistos.isNotEmpty() }
        assertEquals(listOf(VodActivity::class.java.name), vistos)
    }

    @Test fun voltarComAPastaCarregandoFicaNaTela() {
        servidorLento("""{"Items":[]}""")
        val a = naPasta(video()).get()
        chamar("MidiaRedeNavegarKt", "entrar", a, criar("MidiaRedeActivity\$Origem\$Jelly", conta), "pasta9", "Lenta")
        assertTrue(pedidos.await(10, TimeUnit.SECONDS))
        voltar(a)
        assertFalse("VOLTAR fechou a tela", a.isFinishing)
        soltar.countDown(); esperar()
        assertEquals("a pasta largada não abre depois", 2, pilha(a).size)
        assertEquals(false, campo(a, "ocupado"))
    }

    // ---------------------------------------------------------------- Add-ons

    private val item = AddonsProtocolo.Item("tt1", "series", "Série", "", "", "2020", "", "", emptyList())
    private val ep1 = AddonsProtocolo.Video("tt1:1:1", "Um", 1, 1, "", "", "")
    private val ep2 = AddonsProtocolo.Video("tt1:1:2", "Dois", 1, 2, "", "", "")
    private val serie = AddonsProtocolo.Ficha(item, listOf(ep1, ep2), "")

    /** A tela Add-ons com os episódios da série abertos, tendo acabado de tocar o 1º na fonte do grupo "g". */
    private fun naSerie(): ActivityController<AddonsActivity> {
        servidorLento("""{"streams":[{"url":"https://videos.exemplo/2.mp4","name":"F","behaviorHints":{"bingeGroup":"g"}}]}""")
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        val m = AddonsProtocolo.Manifesto("a", "1", "Addon", "", "", listOf("series"), null,
            listOf(AddonsProtocolo.Recurso("stream", null, null)), emptyList(), false, false, false)
        ctx.getSharedPreferences("addons", Context.MODE_PRIVATE).edit()
            .putString("lista", AddonsProtocolo.paraJson(listOf(AddonsProtocolo.Instalado("https://servidor.exemplo", m)))).commit()
        val c = Robolectric.buildActivity(AddonsActivity::class.java).setup()
        ocioso()
        val a = c.get()
        val linhas = listOf(ep1, ep2).map { criar("AddonsActivity\$Linha", IconeMidia.Tipo.VIDEO, it.titulo, null, criar("AddonsActivity\$EpisodioDe", serie, it)) }
        pilha(a) += criar("AddonsActivity\$Nivel", "Série", linhas.toMutableList(), 0, serie, null, item)
        a.javaClass.getDeclaredField("tocandoGrupo").apply { isAccessible = true }.set(a, "g")
        abertos(a)
        return c
    }

    private fun abrirEpisodio(a: AddonsActivity, pos: Int) =
        a.javaClass.getDeclaredMethod("abrir", Int::class.javaPrimitiveType).apply { isAccessible = true }.invoke(a, pos)

    @Test fun okNoProximoEpisodioComecaJaEUmaVezSo() {
        val a = naSerie().get()
        soltar.countDown()
        chamar("AddonsNextEpisodeKt", "contar", a, serie, ep2, 5)
        abrirEpisodio(a, 1)
        val vistos = ArrayList<String>()
        esperar(10_000) { vistos += abertos(a); vistos.isNotEmpty() || pilha(a).size > 2 }
        assertEquals("OK começa já, na mesma fonte", listOf(VodActivity::class.java.name), vistos)
        assertNull("a contagem parou", campo(a, "contando"))
        shadowOf(Looper.getMainLooper()).idleFor(10, TimeUnit.SECONDS); esperar()
        assertEquals("e não toca de novo", emptyList<String>(), abertos(a))
    }

    @Test fun fontesQueChegamDepoisDeSairNaoAbremOVideo() {
        val c = naSerie()
        chamar("AddonsNextEpisodeKt", "seguir", c.get(), serie, ep2)
        assertTrue("pediu as fontes", pedidos.await(10, TimeUnit.SECONDS))
        c.pause().stop()   // HOME
        soltar.countDown(); esperar(10_000) { pilha(c.get()).size > 2 }
        assertEquals("o episódio abriu por cima da HOME", emptyList<String>(), abertos(c.get()))
        assertEquals("as fontes ficam prontas para a volta", 3, pilha(c.get()).size)
    }

    @Test fun voltarComAsFontesCarregandoFicaNaSerie() {
        val a = naSerie().get()
        abrirEpisodio(a, 0)
        assertTrue(pedidos.await(10, TimeUnit.SECONDS))
        voltar(a)
        assertFalse("VOLTAR fechou a tela", a.isFinishing)
        soltar.countDown(); esperar()
        assertEquals("a lista largada não abre depois", 2, pilha(a).size)
    }
}
