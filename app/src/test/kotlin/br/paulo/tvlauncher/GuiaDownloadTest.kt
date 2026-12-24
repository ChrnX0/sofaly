package br.paulo.tvlauncher

import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.view.KeyEvent
import br.paulo.tvlauncher.player.Canal
import br.paulo.tvlauncher.player.EstadoGuia
import br.paulo.tvlauncher.player.FalhaGuia
import br.paulo.tvlauncher.player.FonteTv
import br.paulo.tvlauncher.player.Guia
import br.paulo.tvlauncher.player.GuiaBanco
import br.paulo.tvlauncher.player.InternetReturn
import br.paulo.tvlauncher.player.LimiteGuia
import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.player.PlayerCarga
import br.paulo.tvlauncher.player.PlayerGradeView
import br.paulo.tvlauncher.player.Programa
import br.paulo.tvlauncher.player.Xmltv
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.telas.ChaveiroDeTeste
import java.net.InetAddress
import java.net.ServerSocket
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowNetworkCapabilities

/**
 * O guia vazio da Sala (21/12/2026): o caminho inteiro do download, com um servidor de XMLTV de verdade (socket local)
 * e o guia.db de verdade. O servidor falso conta os pedidos e pode segurar a resposta, como o xmltv.php que demora.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class GuiaDownloadTest {
    private val ctx get() = RuntimeEnvironment.getApplication()
    private val hora = 3_600_000L
    private val agora = System.currentTimeMillis()
    private val servidor = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    private val pedidos = AtomicInteger()
    private val chegou = CountDownLatch(1)
    private val soltar = CountDownLatch(1)
    @Volatile private var corpo = xmltv("Programa")
    @Volatile private var status = "200 OK"
    private val canais = listOf(Canal(id = "c1", nome = "Canal Um", numero = 1, grupo = "", url = "http://127.0.0.1/1", guiaId = "um.br"))
    private var instalouChaveiro = false

    /** Um programa por hora, por 60 h: o provedor manda bem mais do que guardamos. */
    private fun xmltv(titulo: String): String {
        val f = SimpleDateFormat("yyyyMMddHHmmss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        return (0 until 60).joinToString("", "<tv>", "</tv>") { i ->
            val ini = agora - hora / 2 + i * hora
            """<programme channel="um.br" start="${f.format(Date(ini))} +0000" stop="${f.format(Date(ini + hora))} +0000"><title>$titulo $i</title></programme>"""
        }
    }

    @Before fun prepara() {
        instalouChaveiro = java.security.Security.getProvider("AndroidKeyStore") == null
        ChaveiroDeTeste.instalar(); AppContext.app = ctx
        // O PlayerCarga lembra a última tentativa na memória do processo: a de outra classe de teste (a HOME ou a TV ao vivo
        // que pediu o guia) fazia o primeiro teste daqui nem baixar. Apagar uma conta esquece a tentativa.
        PlayerCarga.apagarCache(ctx, "nenhuma")
        PlayerArmazem.pasta(ctx).listFiles { f -> f.name.startsWith("guia") }?.forEach { it.delete() }
        thread(isDaemon = true) {
            while (!servidor.isClosed) runCatching {
                servidor.accept().use { s ->
                    val leitor = s.getInputStream().bufferedReader()
                    while (!leitor.readLine().isNullOrEmpty()) Unit
                    pedidos.incrementAndGet(); chegou.countDown()
                    soltar.await(20, TimeUnit.SECONDS)
                    val b = corpo.toByteArray()
                    s.getOutputStream().apply { write("HTTP/1.1 $status\r\nContent-Length: ${b.size}\r\nConnection: close\r\n\r\n".toByteArray()); write(b); flush() }
                }
            }
        }
        val url = "http://127.0.0.1:${servidor.localPort}"
        PlayerArmazem.adicionar(ctx, "Teste", FonteTv.TIPO_M3U, "$url/lista.m3u", guia = "$url/guia.xml").getOrThrow()
    }

    @After fun limpa() {
        soltar.countDown(); servidor.close()
        PlayerArmazem.fontes(ctx).forEach { PlayerArmazem.apagar(ctx, it.id) }
        if (instalouChaveiro) java.security.Security.removeProvider("AndroidKeyStore")
    }

    @Test fun oGuiaDaMadrugadaAindaTemProgramaNaMadrugadaSeguinte() {
        soltar.countDown()
        val g = PlayerCarga.guia(ctx, canais)
        for (h in listOf(0, 14, 15, 24, 30)) assertEquals("daqui a $h h", setOf("um.br"), g.comProgramaAgora(agora + h * hora))
        assertTrue("não guarda o guia inteiro do provedor", g.comProgramaAgora(agora + 40 * hora).isEmpty())
    }

    /** 3.000 canais de meia em meia hora, canal por canal: 32 h seriam 198 mil linhas, e o teto é 150 mil (Codex, #2339). */
    @Test fun guiaGrandePerdeHorasENuncaCanais() {
        val limiteCanais = 3000; val meia = hora / 2
        val tmp = java.io.File(ctx.cacheDir, "guia-teto.db")
        val banco = GuiaBanco.criar(tmp)
        val limite = LimiteGuia(agora + 14 * hora, agora + 32 * hora, Xmltv.MAX_PROGRAMAS_BANCO, banco::cortar)
        banco.lote { inserir ->
            for (c in 0 until limiteCanais) for (i in 0 until 66) {
                val ini = agora - hora + i * meia
                Programa("c$c", ini, ini + meia, "x").let { if (limite.aceita(it)) inserir(it) }
            }
        }
        assertTrue(banco.concluir(indexar = true))
        val g = Guia(GuiaBanco.abrir(tmp)!!)
        assertEquals("todos os canais têm o miolo", limiteCanais, g.comProgramaAgora(agora + 13 * hora).size)
        assertTrue("sobra lugar: guarda mais que as 14 h", limite.ate > agora + 14 * hora)
        assertEquals("e igual para todos", limiteCanais, g.comProgramaAgora(limite.ate - meia).size)
        assertTrue(limite.linhas <= Xmltv.MAX_PROGRAMAS_BANCO)
    }

    @Test fun loteDesfeitoDevolveAContaDoLimite() {
        val limite = LimiteGuia(10, 20, 2) { 1 }
        fun p(ini: Long) = Programa("a", ini, ini + 1, "x")
        runCatching { limite.lote { limite.aceita(p(0)); limite.aceita(p(15)); limite.aceita(p(1)); error("rede caiu") } }
        assertEquals(listOf(20L, 0L, 2L), listOf(limite.ate, limite.linhas.toLong(), limite.resta.toLong()))
        assertTrue(limite.aceita(p(0)) && limite.aceita(p(15)) && limite.aceita(p(1)))   // a cauda cede o lugar ao miolo
        assertEquals(10L, limite.ate); assertEquals(0, limite.resta)
        assertTrue(!limite.aceita(p(2)))
    }

    @Test fun quemAbreNoMeioDoDownloadEsperaERecebeOGuia() {
        thread(isDaemon = true) { PlayerCarga.guia(ctx, canais) }   // a HOME, baixando
        assertTrue(chegou.await(20, TimeUnit.SECONDS))
        var doPlayer: Guia? = null
        val player = thread(isDaemon = true) { doPlayer = PlayerCarga.guia(ctx, canais) }
        player.join(500)
        soltar.countDown()
        player.join(20_000)
        assertEquals(setOf("um.br"), doPlayer?.comProgramaAgora(agora))
        assertEquals("um download só", 1, pedidos.get())
    }

    @Test fun oGuiaGuardadoAcompanhaOArquivo() {
        soltar.countDown()
        assertNull(PlayerCarga.guiaGuardado(ctx))
        PlayerCarga.guia(ctx, canais)
        val antes = PlayerCarga.guiaGuardado(ctx)!!
        assertSame("sem mudança no disco, o mesmo objeto (nada é redesenhado)", antes, PlayerCarga.guiaGuardado(ctx))
        corpo = xmltv("Título novo e mais comprido")
        PlayerCarga.guia(ctx, canais, forcar = true)   // outro processo baixou
        val depois = PlayerCarga.guiaGuardado(ctx)!!
        assertNotSame(antes, depois)
        assertEquals("Título novo e mais comprido 0", depois.titulosAgora(agora)["um.br"])
    }

    private fun internet(validada: Boolean) {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        @Suppress("DEPRECATION") for (rede in cm.allNetworks) {
            val caps = ShadowNetworkCapabilities.newInstance()
            if (validada) shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            shadowOf(cm).setNetworkCapabilities(rede, caps)
        }
    }

    /** Como a última tentativa, de qualquer processo, deixa o disco quando falha sem internet. */
    private fun falhouSemInternet() = java.io.File(PlayerArmazem.pasta(ctx), "guia.tentativa").writeText(FalhaGuia.SEM_INTERNET.name)

    @Test fun semInternetTentaDeNovoQuandoElaVoltaENaoAntes() {
        soltar.countDown(); internet(false); status = "503 X"
        assertTrue(PlayerCarga.guiaNaoCarregou(ctx, PlayerCarga.guia(ctx, canais)))
        assertEquals(FalhaGuia.SEM_INTERNET, PlayerCarga.falhaDoGuia(ctx))
        val gastos = pedidos.get()
        status = "200 OK"
        assertFalse("sem internet, não insiste", PlayerCarga.guiaVelho(ctx))
        PlayerCarga.guia(ctx, canais); assertEquals(gastos, pedidos.get())
        internet(true)
        assertTrue(PlayerCarga.guiaVelho(ctx))
        val g = PlayerCarga.guia(ctx, canais)
        assertEquals(setOf("um.br"), g.comProgramaAgora(agora))
        assertNull("deu certo: a falha some", PlayerCarga.falhaDoGuia(ctx))
        assertFalse(PlayerCarga.guiaNaoCarregou(ctx, g))
    }

    /** Codex, #2341: a internet volta, a HOME começa antes e a TV ao vivo pergunta no meio. Ela espera e recebe o guia. */
    @Test fun comAHomeBaixandoATvAoVivoEsperaEmVezDeFicarComOVelho() {
        falhouSemInternet(); internet(true)
        thread(isDaemon = true) { PlayerCarga.guia(ctx, canais) }
        assertTrue(chegou.await(20, TimeUnit.SECONDS))
        assertTrue("download em andamento", PlayerCarga.guiaVelho(ctx))
        thread(isDaemon = true) { Thread.sleep(500); soltar.countDown() }
        assertEquals(setOf("um.br"), PlayerCarga.guia(ctx, canais).comProgramaAgora(agora))
        assertEquals(1, pedidos.get())
        assertFalse("acabou: nada a esperar", PlayerCarga.guiaVelho(ctx))
        // A trava de fora deste objeto (o outro processo) também conta.
        java.io.RandomAccessFile(java.io.File(PlayerArmazem.pasta(ctx), "guia.lock"), "rw").use { a ->
            a.channel.lock().use { assertTrue(PlayerCarga.guiaVelho(ctx)) }
        }
        assertFalse(PlayerCarga.guiaVelho(ctx))
    }

    /** Codex, #2341: guia novo pela data, sem nada no ar, cuja troca falhou sem internet. */
    @Test fun guiaNovoSemNadaNoArTambemVoltaComAInternet() {
        soltar.countDown(); internet(true)
        val bom = corpo
        corpo = "<tv>" + bom.substringAfter("<tv>").split("</programme>").drop(6).joinToString("</programme>")   // só daqui a 5 h
        assertTrue(PlayerCarga.guia(ctx, canais).comProgramaAgora(agora).isEmpty())
        internet(false); falhouSemInternet()
        assertFalse(PlayerCarga.guiaVelho(ctx))
        corpo = bom; internet(true)
        assertTrue(PlayerCarga.guiaVelho(ctx))
        assertEquals(setOf("um.br"), PlayerCarga.guia(ctx, canais).comProgramaAgora(agora))
        falhouSemInternet()
        assertFalse("falhou, mas o guia guardado serve", PlayerCarga.guiaVelho(ctx))
    }

    @Test fun falhaDoServidorEsperaUmaHora() {
        soltar.countDown(); internet(true); status = "503 X"
        assertTrue(PlayerCarga.guiaNaoCarregou(ctx, PlayerCarga.guia(ctx, canais)))
        assertEquals(FalhaGuia.SERVIDOR, PlayerCarga.falhaDoGuia(ctx))
        val gastos = pedidos.get()
        assertFalse("a internet sempre esteve de pé", PlayerCarga.guiaVelho(ctx))
        assertFalse(PlayerCarga.guiaQuandoAInternetVolta(ctx))
        PlayerCarga.guia(ctx, canais); assertEquals(gastos, pedidos.get())
        assertFalse(FalhaGuia.podeTentar(FalhaGuia.SERVIDOR, agora, agora + hora - 1) { true })
        assertTrue(FalhaGuia.podeTentar(FalhaGuia.SERVIDOR, agora, agora + hora) { true })
    }

    /** O servidor respondeu e o guia não tem os nossos canais: isso é "sem guia" de verdade, e não falha. */
    @Test fun guiaSemOsNossosCanaisNaoEFalha() {
        soltar.countDown(); internet(true); corpo = "<tv></tv>"
        assertFalse(PlayerCarga.guiaNaoCarregou(ctx, PlayerCarga.guia(ctx, canais)))
        assertEquals(1, pedidos.get())
    }

    @Test fun aInternetQueVoltaChamaOGuiaNosDoisProcessos() {
        assertTrue(CodeSource.file("HistoricoRede.kt").readText().substringAfter("override fun onCapabilitiesChanged").contains("PlayerCarga.guiaQuandoAInternetVolta(app)"))
        val tela = CodeSource.file("PlayerActivity.kt").readText()
        assertTrue(tela.contains("InternetReturn(this) { tela.post { if (visivel && !isDestroyed) recarregarGuiaSeVelho() } }"))
        // Fora do "se mudou": quem sai e volta ainda sem internet tem de voltar a escutar.
        assertTrue(Regex("""usarGuia\(fica, falhou\).*\n\s*esperarInternetSeFalhou\(\)""").containsMatchIn(tela))
        assertTrue(tela.substringAfter("override fun onStop()").substringBefore("override fun onDestroy()").contains("esperaInternet.soltar()"))
    }

    @Test fun avisaSoQuandoAInternetVoltaEEnquantoEscuta() {
        val cm = ctx.getSystemService(ConnectivityManager::class.java); val sombra = shadowOf(cm)
        val rede = cm.activeNetwork!!
        fun caps(validada: Boolean) = ShadowNetworkCapabilities.newInstance().also { if (validada) shadowOf(it).addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) }
        val base = sombra.networkCallbacks.toSet(); var voltas = 0
        val espera = InternetReturn(ctx) { voltas++ }
        espera.ouvir(); espera.ouvir()
        val ouvinte = (sombra.networkCallbacks - base).single()
        ouvinte.onCapabilitiesChanged(rede, caps(false)); assertEquals(0, voltas)
        repeat(3) { ouvinte.onCapabilitiesChanged(rede, caps(true)) }; assertEquals("sinal repetido não é volta", 1, voltas)
        ouvinte.onLost(rede); ouvinte.onCapabilitiesChanged(rede, caps(true)); assertEquals(2, voltas)
        espera.soltar(); assertEquals(base, sombra.networkCallbacks.toSet())
        espera.ouvir(); assertEquals("volta a escutar depois de solto", 1, (sombra.networkCallbacks - base).size); espera.soltar()
    }

    @Test fun aGradeDizCarregandoEnquantoBaixaESemGuiaSoNoFim() {
        val semId = Canal(id = "c2", nome = "Canal Dois", numero = 2, grupo = "", url = "http://127.0.0.1/2")
        val grade = PlayerGradeView(ctx, {}, {})
        fun fala(tecla: Int): String { grade.onKeyDown(tecla, KeyEvent(KeyEvent.ACTION_DOWN, tecla)); return grade.contentDescription.toString() }
        val carregando = ctx.getString(R.string.player_guia_carregando); val sem = ctx.getString(R.string.player_sem_guia_curto)
        grade.estadoGuia = EstadoGuia.BAIXANDO
        grade.abrir(canais + semId, Guia(emptyList()), "Todos", canais[0])
        assertTrue("canal sem id nunca terá guia", fala(KeyEvent.KEYCODE_DPAD_DOWN).endsWith(sem))
        assertTrue(fala(KeyEvent.KEYCODE_DPAD_UP).endsWith(carregando))
        grade.estadoGuia = EstadoGuia.FALHOU
        assertTrue("canal sem id nunca terá guia", fala(KeyEvent.KEYCODE_DPAD_DOWN).endsWith(sem))
        assertTrue("falha do download não é \"sem guia\"", fala(KeyEvent.KEYCODE_DPAD_UP).endsWith(ctx.getString(R.string.player_guia_falhou)))
        grade.estadoGuia = EstadoGuia.PRONTO
        assertTrue(fala(KeyEvent.KEYCODE_DPAD_UP).endsWith(sem))
        grade.visibility = android.view.View.GONE
    }

    @Test fun oPlayerMostraOGuiaGuardadoAntesDeBaixar() {
        val carga = CodeSource.file("PlayerChannelInfo.kt").readText()
        assertTrue(carga.indexOf("PlayerCarga.guiaGuardado(this)") in 0 until carga.indexOf("PlayerCarga.guia(this, atualizarLista(lidos))"))
        val recarga = CodeSource.file("PlayerActivity.kt").readText().substringAfter("fun recarregarGuiaSeVelho()").substringBefore("private val redesenharGuia")
        assertTrue(recarga.contains("PlayerCarga.guiaGuardado(this)") && recarga.contains("it !== guia"))
    }
}
