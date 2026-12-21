package br.paulo.tvlauncher

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import br.paulo.tvlauncher.player.LiveLoadPolicy
import br.paulo.tvlauncher.player.LiveRecusa
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * TV ao vivo não repete 401/403/512 (Sala, 07/12/2026: 403 em todos os canais e o player pedia de novo a cada ~10 s, o
 * que agrava o bloqueio do provedor). O Media3 não pede de novo; a tela para, libera a conexão e tenta UMA vez após 60 s.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class LiveLoadPolicyTest {
    private val spec = DataSpec(Uri.parse("http://provedor.exemplo:8080/live/u/p/1.ts"))
    private fun resposta(c: Int) = HttpDataSource.InvalidResponseCodeException(c, "status $c", null, emptyMap(), spec, ByteArray(0))
    private fun espera(e: IOException, vezes: Int = 2) = LiveLoadPolicy().getRetryDelayMsFor(LoadErrorHandlingPolicy.LoadErrorInfo(
        LoadEventInfo(LoadEventInfo.getNewId(), spec, 0L), MediaLoadData(C.DATA_TYPE_MEDIA), e, vezes))

    @Test fun recusaDoProvedorNaoEPedidaDeNovoPeloMedia3() {
        for (c in listOf(401, 403, 512)) {
            assertEquals("$c", C.TIME_UNSET, espera(resposta(c)))
            assertEquals("$c em IOException", C.TIME_UNSET, espera(IOException("carga", resposta(c))))
        }
    }

    @Test fun quedaDeRedeEErroDeServidorSeguemAsTentativasDeSempre() {
        for (c in listOf(404, 500, 502, 503)) assertNotEquals("$c", C.TIME_UNSET, espera(resposta(c)))
        assertNotEquals(C.TIME_UNSET, espera(IOException("sem rede")))
    }

    @Test fun soAPrimeiraRecusaDoCanalGanhaUmaNovaTentativa() {
        val ja = HashSet<String>()
        assertTrue(LiveRecusa.tentarDeNovo("c1", ja))
        assertFalse(LiveRecusa.tentarDeNovo("c1", ja))
        assertTrue(LiveRecusa.tentarDeNovo("c2", ja))   // outro canal: conta própria
        assertEquals(60_000L, LiveRecusa.ESPERA_MS)
        assertTrue(LiveRecusa.recusa(403)); assertFalse(LiveRecusa.recusa(404)); assertFalse(LiveRecusa.recusa(null))
    }

    @Test fun oPlayerPara_esperaUmMinuto_eNaoTrocaDeVarianteNemReserva() {
        val f = CodeSource.file("PlayerActivity.kt").readText()
        val erro = CodeSource.file("PlayerLiveEvents.kt").readText().substringAfter("override fun onPlayerError(").substringBefore("// Mesmo canal em outra variante")
        assertTrue(erro.contains("LiveRecusa.recusa(VodLoadPolicy.httpStatus(erro))"))
        assertTrue("libera a conexão", erro.contains("p.stop()"))
        assertTrue(erro.contains("LiveRecusa.ESPERA_MS"))
        assertFalse("nada de reserva antes da espera", erro.contains("trocarPorReserva"))
        assertTrue("usa a política sem repetição", f.contains("setLoadErrorHandlingPolicy(LiveLoadPolicy())"))
        val tocar = f.substringAfter("internal fun tocar(").substringBefore("private val ouvinte")
        assertTrue("fecha o canal anterior antes do novo", tocar.indexOf("p.stop()") in 0 until tocar.indexOf("p.setMediaSource("))
    }
}
