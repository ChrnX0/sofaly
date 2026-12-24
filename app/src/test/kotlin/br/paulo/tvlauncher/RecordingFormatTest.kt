package br.paulo.tvlauncher

import android.app.Application
import br.paulo.tvlauncher.player.Canal
import br.paulo.tvlauncher.player.FormatoAoVivo
import br.paulo.tvlauncher.player.GravacaoCanal
import br.paulo.tvlauncher.player.RecordingFormat
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/**
 * A gravação no formato que o servidor atende (24/12/2026): recusa do .ts, .m3u8 que é MPEG-TS sem fim e chave sem fim.
 * Servidor de verdade (socket local). Os prazos são a prova: antes a leitura sem fim nunca voltava.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class RecordingFormatTest {
    private val app: Application = RuntimeEnvironment.getApplication()
    private val servidor = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    private val base = "http://127.0.0.1:${servidor.localPort}"
    private val pacote = ByteArray(188) { if (it == 0) 0x47 else it.toByte() }
    private val pedidos = CopyOnWriteArrayList<String>()
    /** O que cada caminho responde: null = fluxo MPEG-TS sem fim; ausente = 403. */
    @Volatile private var respostas = emptyMap<String, ByteArray?>()

    @Before fun liga() {
        AppContext.app = app
        thread(isDaemon = true) { while (!servidor.isClosed) runCatching { servidor.accept().let { s -> thread(isDaemon = true) { runCatching { atender(s) } } } } }
    }
    @After fun desliga() {
        servidor.close()
        app.getSharedPreferences(Prefs.PLAYER, 0).edit().clear().commit()
    }

    private fun atender(s: java.net.Socket) = s.use {
        val leitor = s.getInputStream().bufferedReader()
        val caminho = leitor.readLine().orEmpty().split(' ')[1]
        while (!leitor.readLine().isNullOrEmpty()) Unit
        pedidos += caminho
        val saida = s.getOutputStream()
        fun cabecalho(status: String, tamanho: Int?) =
            saida.write("HTTP/1.1 $status\r\n${tamanho?.let { "Content-Length: $it\r\n" }.orEmpty()}Connection: close\r\n\r\n".toByteArray())
        if (caminho !in respostas) { cabecalho("403 Forbidden", 0); return@use }
        val r = respostas[caminho]
        cabecalho("200 OK", r?.size)
        if (r != null) saida.write(r) else while (true) { repeat(10) { saida.write(pacote) }; saida.flush(); Thread.sleep(5) }
    }

    private fun canal(id: Int) = Canal("c$id", "Canal $id", id, url = "$base/live/u/p/$id.ts")
    private fun lista(vararg linhas: String) = ("#EXTM3U\n#EXT-X-TARGETDURATION:1\n" + linhas.joinToString("\n") + "\n#EXT-X-ENDLIST\n").toByteArray()

    @Test(timeout = 20_000) fun servidorQueRecusaOTsGravaEmHls() {
        respostas = mapOf("/live/u/p/1.m3u8" to lista("#EXTINF:1,", "a.ts"), "/live/u/p/a.ts" to pacote, "/live/u/p/2.m3u8" to lista("#EXTINF:1,", "a.ts"))
        assertTrue(pacote.contentEquals(RecordingFormat.open(app, canal(1)).use { it.readBytes() }))
        assertEquals(listOf("/live/u/p/1.ts", "/live/u/p/1.m3u8", "/live/u/p/a.ts"), pedidos.take(3))
        pedidos.clear()
        RecordingFormat.open(app, canal(2)).use { it.readBytes() }
        assertEquals("servidor anotado: direto no .m3u8", "/live/u/p/2.m3u8", pedidos.first())
    }

    @Test(timeout = 20_000) fun recusaNosDoisFormatosNaoAnotaOServidor() {
        val e = runCatching { RecordingFormat.open(app, canal(1)) }.exceptionOrNull()
        assertEquals(403, (e as GravacaoCanal.HttpRecusado).codigo)
        assertFalse(FormatoAoVivo.deveUsarHls(app, canal(1).url))
    }

    @Test(timeout = 20_000) fun m3u8QueEhMpegTsDiretoVaiParaOArquivo() {
        respostas = mapOf("/live/u/p/1.m3u8" to null)
        val lido = ByteArray(188 * 2)
        GravacaoCanal.abrir("$base/live/u/p/1.m3u8").use { e -> var n = 0; while (n < lido.size) n += e.read(lido, n, lido.size - n) }
        assertTrue((pacote + pacote).contentEquals(lido))
    }

    @Test(timeout = 20_000) fun chaveSemFimERecusada() {
        respostas = mapOf("/c/i.m3u8" to lista("#EXT-X-KEY:METHOD=AES-128,URI=\"k\"", "#EXTINF:1,", "a.ts"), "/c/k" to null, "/c/a.ts" to pacote)
        val e = runCatching { GravacaoCanal.abrir("$base/c/i.m3u8").use { it.readBytes() } }.exceptionOrNull()
        assertTrue("$e", e is IOException && "chave" in e.message.orEmpty())
    }
}
