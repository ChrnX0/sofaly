package br.paulo.tvlauncher

import android.net.Uri
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import br.paulo.tvlauncher.player.AddonsProtocolo
import br.paulo.tvlauncher.player.PlayerEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.ConscryptMode
import java.io.IOException

/** Stream de add-on que redireciona (3xx) para dentro de casa ou para a tailnet não toca (segurança por diferença, 08/12/2026). */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
class GuardaDeDestinoTest {
    /** Finge o DefaultHttpDataSource: abre o pedido e acaba em [destinoFinal] (o que um 302 faria). */
    private class Falso(private val destinoFinal: String) : DataSource {
        var fechou = false
        private var uri: Uri? = null
        override fun addTransferListener(t: TransferListener) {}
        override fun open(dataSpec: DataSpec): Long { uri = Uri.parse(destinoFinal); return 100 }
        override fun read(buffer: ByteArray, offset: Int, length: Int) = -1
        override fun getUri(): Uri? = uri
        override fun close() { fechou = true; uri = null }
    }

    private fun abrir(fim: String): Falso {
        val f = Falso(fim)
        PlayerEngine.GuardaDeDestino(f, AddonsProtocolo::urlDeMidiaPermitida).open(DataSpec(Uri.parse("https://cdn.exemplo.invalid/v")))
        return f
    }

    @Test fun redirectParaHostPublicoToca() {
        assertEquals(false, abrir("https://outro.exemplo.invalid/v.mp4").fechou)
    }

    @Test fun redirectParaCasaOuTailnetFalhaEFecha() {
        for (ruim in listOf("http://192.168.1.1/admin", "http://10.0.0.5/v", "http://100.100.100.100/v", "http://127.0.0.1:8080/", "http://tv.local/x")) {
            val f = Falso(ruim)
            try {
                PlayerEngine.GuardaDeDestino(f, AddonsProtocolo::urlDeMidiaPermitida).open(DataSpec(Uri.parse("https://cdn.exemplo.invalid/v")))
                fail("deveria recusar $ruim")
            } catch (e: IOException) {
                assertTrue(ruim, f.fechou)
            }
        }
    }
}
