package br.paulo.tvlauncher

import android.app.Activity
import br.paulo.tvlauncher.player.Canal
import br.paulo.tvlauncher.player.FonteTv
import br.paulo.tvlauncher.player.M3u
import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.player.PlayerDados
import br.paulo.tvlauncher.telas.ChaveiroDeTeste
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowLooper
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * A lista M3U em que o endereço de cada canal leva um token que muda (rodada final, 24/12/2026): os canais são os mesmos
 * e só a URL troca. A TV ao vivo comparava os ids e seguia com o token velho; e, aberta há horas (singleTask), nunca
 * relia a lista. Servidor de verdade (socket local), arquivos de verdade e a PlayerActivity inteira.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
@ConscryptMode(ConscryptMode.Mode.OFF)
class LiveListRefreshTest {
    private val ctx get() = RuntimeEnvironment.getApplication()
    private val servidor = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    private val base = "http://127.0.0.1:${servidor.localPort}"
    @Volatile private var lista = ""
    private var instalouChaveiro = false
    private lateinit var fonte: FonteTv
    private var tela: ActivityController<PlayerActivity>? = null

    private fun m3u(token: Int) = "#EXTM3U\n" + (1..3).joinToString("") { "#EXTINF:-1 tvg-id=\"c$it\",Canal $it\n$base/live/$it.ts?token=$token\n" }

    @Before fun prepara() {
        instalouChaveiro = java.security.Security.getProvider("AndroidKeyStore") == null
        ChaveiroDeTeste.instalar(); AppContext.app = ctx
        thread(isDaemon = true) {
            while (!servidor.isClosed) runCatching {
                servidor.accept().use { s ->
                    val leitor = s.getInputStream().bufferedReader()
                    val pedido = leitor.readLine().orEmpty()
                    while (!leitor.readLine().isNullOrEmpty()) Unit
                    val corpo = if ("/lista.m3u" in pedido) lista.toByteArray() else ByteArray(0)
                    val status = if (corpo.isEmpty()) "403 Forbidden" else "200 OK"
                    s.getOutputStream().apply { write("HTTP/1.1 $status\r\nContent-Length: ${corpo.size}\r\nConnection: close\r\n\r\n".toByteArray()); write(corpo); flush() }
                }
            }
        }
        fonte = PlayerArmazem.adicionar(ctx, "Teste", FonteTv.TIPO_M3U, "$base/lista.m3u").getOrThrow()
    }

    @After fun limpa() {
        runCatching { tela?.pause()?.stop()?.destroy() }
        servidor.close()
        PlayerArmazem.fontes(ctx).forEach { PlayerArmazem.apagar(ctx, it.id) }
        if (instalouChaveiro) java.security.Security.removeProvider("AndroidKeyStore")
    }

    private fun guardar(token: Int, horas: Int) = PlayerArmazem.arquivoCanais(ctx, fonte).apply {
        writeText(PlayerDados.canaisParaJson(M3u.ler(m3u(token)), fonte))
        java.io.File("$path.bin").delete()
        setLastModified(System.currentTimeMillis() - horas * 3_600_000L)
    }

    private fun <T> campo(a: Activity, nome: String): T {
        @Suppress("UNCHECKED_CAST")
        return PlayerActivity::class.java.getDeclaredField(nome).apply { isAccessible = true }.get(a) as T
    }
    private fun tokens(a: Activity) = campo<List<Canal>>(a, "canais").map { it.url.substringAfter("token=") }.toSet()

    private fun esperar(oque: String, pronto: () -> Boolean) {
        val ate = System.currentTimeMillis() + 15_000
        while (!pronto()) {
            assertTrue("não aconteceu: $oque", System.currentTimeMillis() < ate)
            Thread.sleep(30); ShadowLooper.idleMainLooper(30, TimeUnit.MILLISECONDS)
        }
    }

    private fun abrir() = Robolectric.buildActivity(PlayerActivity::class.java).also { tela = it }.setup().get()

    @Test fun listaVencidaTrocaOTokenMesmoComOsMesmosCanais() {
        guardar(token = 1, horas = 13); lista = m3u(2)
        val a = abrir()
        esperar("lista com o token novo") { tokens(a) == setOf("2") }
        // O canal no vídeo também passa para o endereço novo: é o que a nova tentativa, a gravação e o Cast usam.
        assertEquals("$base/live/1.ts?token=2", campo<Canal>(a, "atual").url)
        assertEquals("$base/live/1.ts?token=2", campo<Canal>(a, "tocando").url)
    }

    @Test fun voltarATelaPegaAListaQueOutroProcessoBaixou() {
        guardar(token = 1, horas = 1); lista = ""
        val a = abrir()
        esperar("canal da lista guardada") { campo<Canal?>(a, "atual") != null && !campo<Boolean>(a, "recarregandoGuia") }
        assertEquals(setOf("1"), tokens(a))
        tela!!.pause().stop()
        guardar(token = 2, horas = 0)   // a HOME (ou a madrugada) baixou
        tela!!.start().resume()
        esperar("lista do disco") { tokens(a) == setOf("2") }
    }

    @Test fun apagarTodasAsContasTiraOsCanaisDaTela() {
        guardar(token = 1, horas = 1); lista = ""
        val a = abrir()
        esperar("canal da lista guardada") { campo<Canal?>(a, "atual") != null && !campo<Boolean>(a, "recarregandoGuia") }
        tela!!.pause().stop()
        assertTrue(PlayerArmazem.apagar(ctx, fonte.id))
        tela!!.start().resume()
        esperar("sem canais") { campo<List<Canal>>(a, "canais").isEmpty() }
        assertEquals(null, campo<Canal?>(a, "atual"))
        assertEquals(null, campo<Canal?>(a, "tocando"))
    }

    @Test fun servidorForaDoArNaoTiraOsCanais() {
        guardar(token = 1, horas = 1); lista = ""
        val a = abrir()
        esperar("canal da lista guardada") { campo<Canal?>(a, "atual") != null && !campo<Boolean>(a, "recarregandoGuia") }
        tela!!.pause().stop()
        PlayerArmazem.arquivoCanais(ctx, fonte).delete()   // sem cópia e sem servidor: a lista nova sai vazia
        tela!!.start().resume()
        esperar("conferência acabar") { !campo<Boolean>(a, "recarregandoGuia") }
        assertEquals(setOf("1"), tokens(a))
    }

    @Test fun semListaTentaDeNovoAoVoltar() {
        lista = ""
        val a = abrir()
        esperar("primeira carga acabar") { !campo<Boolean>(a, "recarregandoGuia") }
        assertTrue(campo<List<Canal>>(a, "canais").isEmpty())
        tela!!.pause().stop()
        lista = m3u(1)   // o servidor voltou
        tela!!.start().resume()
        esperar("canais") { campo<Canal?>(a, "atual") != null }
        assertEquals(3, campo<List<Canal>>(a, "canais").size)
    }
}
