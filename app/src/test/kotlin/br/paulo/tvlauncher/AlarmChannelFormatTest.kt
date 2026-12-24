package br.paulo.tvlauncher

import android.content.Intent
import android.net.Uri
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import br.paulo.tvlauncher.alarm.AlarmChannelSource
import br.paulo.tvlauncher.alarm.AlarmChannelSource.Attempt
import br.paulo.tvlauncher.alarm.Despertador
import br.paulo.tvlauncher.alarm.SomAlarme
import br.paulo.tvlauncher.player.FonteTv
import br.paulo.tvlauncher.player.FormatoAoVivo
import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.player.PlayerCarga
import br.paulo.tvlauncher.telas.ChaveiroDeTeste
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowLooper

/**
 * Acordar com o canal num provedor que recusa o .ts (403) e atende o .m3u8: o alarme caía sempre no som suave, mesmo com
 * a TV ao vivo tocando o canal (24/12/2026). Aqui um servidor de verdade recusa um e atende o outro.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
@ConscryptMode(ConscryptMode.Mode.OFF)
class AlarmChannelFormatTest {
    private val ctx get() = RuntimeEnvironment.getApplication()
    private val servidor = ServerSocket(0, 20, InetAddress.getByName("127.0.0.1"))
    private val base = "http://127.0.0.1:${servidor.localPort}"
    private val pedidos = CopyOnWriteArrayList<String>()
    private var instalouChaveiro = false

    @Before fun prepara() {
        instalouChaveiro = java.security.Security.getProvider("AndroidKeyStore") == null
        ChaveiroDeTeste.instalar(); AppContext.app = ctx
        thread(isDaemon = true) {
            while (!servidor.isClosed) runCatching {
                servidor.accept().use { s ->
                    val leitor = s.getInputStream().bufferedReader()
                    val caminho = leitor.readLine().split(' ')[1]
                    while (!leitor.readLine().isNullOrEmpty()) Unit
                    pedidos += caminho
                    if (caminho.endsWith("7.ts")) Thread.sleep(300)   // recusa que demora, como na internet
                    val (status, corpo) = when {
                        caminho == "/lista.m3u" -> "200 OK" to "#EXTM3U\n#EXTINF:-1,Canal Um\n$base/live/u/s/7.ts\n"
                        caminho.endsWith(".m3u8") -> "200 OK" to "#EXTM3U\n#EXT-X-TARGETDURATION:6\n#EXT-X-MEDIA-SEQUENCE:1\n#EXTINF:6,\n/pedaco1.ts\n"
                        else -> "403 Forbidden" to ""
                    }
                    s.getOutputStream().apply {
                        write("HTTP/1.1 $status\r\nContent-Length: ${corpo.length}\r\nConnection: close\r\n\r\n$corpo".toByteArray()); flush()
                    }
                }
            }
        }
    }

    @After fun limpa() {
        servidor.close()
        PlayerArmazem.fontes(ctx).forEach { PlayerArmazem.apagar(ctx, it.id) }
        Despertador.listar(ctx).forEach { Despertador.apagar(ctx, it.id) }
        if (instalouChaveiro) java.security.Security.removeProvider("AndroidKeyStore")
    }

    @Test fun provedorQueRecusaOTsAcordaPeloM3u8() {
        PlayerArmazem.adicionar(ctx, "Teste", FonteTv.TIPO_M3U, "$base/lista.m3u").getOrThrow()
        val canal = PlayerCarga.canais(ctx, forcar = true).single()
        PlayerArmazem.definirUltimoCanal(ctx, canal)
        val alarme = Despertador.salvar(ctx, Despertador.Alarme(0, 7, 0, 0, "Acordar", true, som = SomAlarme.CANAL))
        val c = Robolectric.buildActivity(AlarmeTocandoActivity::class.java,
            Intent(ctx, AlarmeTocandoActivity::class.java).putExtra(Despertador.EXTRA_ID, alarme.id)).setup()
        val ate = System.currentTimeMillis() + 15_000
        // O relógio simulado precisa andar: a thread do player espera por ele para ver a recusa que chegou depois.
        while (pedidos.none { it == "/pedaco1.ts" } && System.currentTimeMillis() < ate) { ShadowLooper.idleMainLooper(20, TimeUnit.MILLISECONDS); Thread.sleep(20) }
        c.pause().stop().destroy()
        val doCanal = pedidos.filter { it != "/lista.m3u" }
        assertEquals("a recusa não se repete e o outro formato vem logo depois: $doCanal", listOf("/live/u/s/7.ts", "/live/u/s/7.m3u8"), doCanal.take(2))
        assertTrue("a playlist foi lida e o canal começou a baixar: $doCanal", "/pedaco1.ts" in doCanal)
    }

    private val ts = "http://provedor.exemplo:8080/live/u/s/7.ts"
    private val hls = "http://provedor.exemplo:8080/live/u/s/7.m3u8"
    private fun recusa(c: Int) = IOException("carga", HttpDataSource.InvalidResponseCodeException(c, "x", null, emptyMap(), DataSpec(Uri.parse(ts)), ByteArray(0)))
    private val naoEHls = IOException("Input does not start with the #EXTM3U header.")
    private val naoETs = IOException("None of the available extractors could read the stream.")

    @Test fun cadaFormatoUmaVezSo() {
        val f = AlarmChannelSource(ts)
        assertEquals(Attempt(hls), f.next(recusa(403)))
        assertEquals("TS dentro do .m3u8", Attempt(hls, asTs = true), f.next(naoEHls))
        assertNull("já tentado: som suave", f.next(naoETs))
        assertNull(AlarmChannelSource(ts).next(IOException("sem rede")))
        assertNull(AlarmChannelSource(ts).next(recusa(404)))
        assertNull("o .m3u8 recusado não tem outro formato", AlarmChannelSource(hls).next(recusa(403)))
        assertNull("lista comum não vira Xtream", AlarmChannelSource("http://radio.exemplo/canal.ts").next(recusa(403)))
        assertEquals("anotação velha do servidor", Attempt(hls), AlarmChannelSource(hls, asTs = true).next(naoETs))
    }

    @Test fun comecaPeloQueATvAoVivoAnotou() {
        assertEquals(Attempt(ts), AlarmChannelSource.of(ctx, ts).current)
        FormatoAoVivo.lembrarHls(ctx, ts)
        assertEquals(Attempt(hls), AlarmChannelSource.of(ctx, ts).current)
        FormatoAoVivo.lembrarTsDireto(ctx, ts)
        assertEquals(Attempt(hls, asTs = true), AlarmChannelSource.of(ctx, ts).current)
    }
}
