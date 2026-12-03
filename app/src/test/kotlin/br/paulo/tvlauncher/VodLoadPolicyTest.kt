package br.paulo.tvlauncher

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import br.paulo.tvlauncher.player.PlaybackFailure
import br.paulo.tvlauncher.player.VodLoadPolicy
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * A política do Media3 no player de filmes (VodLoadPolicy, caça 02/12/2026) com as exceções de verdade do Media3:
 * o status HTTP sai da corrente de causas como chega na tela (ExoPlaybackException) e no carregador (IOException), e
 * só o que pedir de novo não muda fica sem as tentativas do Media3: 404/410 antes de o vídeo tocar, 401 e 512 sempre.
 * Um 404 com o filme tocando é um segmento do HLS (Xtream .m3u8, transcode do Plex/Jellyfin) e segue tentando.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class VodLoadPolicyTest {
    private val spec = DataSpec(Uri.parse("http://provedor.exemplo:8080/movie/u/p/1.m3u8"))

    private fun resposta(codigo: Int): HttpDataSource.InvalidResponseCodeException =
        HttpDataSource.InvalidResponseCodeException(codigo, "status $codigo", null, emptyMap(), spec, ByteArray(0))

    private fun info(e: IOException, vezes: Int = 2) = LoadErrorHandlingPolicy.LoadErrorInfo(
        LoadEventInfo(LoadEventInfo.getNewId(), spec, 0L), MediaLoadData(C.DATA_TYPE_MEDIA), e, vezes)

    /** O que a política do Media3 responde para [e]: TIME_UNSET = não pedir de novo. */
    private fun espera(e: IOException, tocou: Boolean, vezes: Int = 2): Long =
        VodLoadPolicy { tocou }.getRetryDelayMsFor(info(e, vezes))

    // ---------------------------------------------------------------- o status HTTP na corrente de causas

    @Test fun status_sai_da_excecao_do_media3_e_das_causas() {
        for (c in listOf(404, 410, 403, 503, 401, 512)) {
            val e = resposta(c)
            assertEquals("$c direto", c, VodLoadPolicy.httpStatus(e))
            // como chega no carregador: dentro de outra IOException
            assertEquals("$c em IOException", c, VodLoadPolicy.httpStatus(IOException("carga", e)))
            // como chega na tela (onPlayerError): ExoPlaybackException de fonte com o código 2004
            val tela = ExoPlaybackException.createForSource(e, PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS)
            assertEquals("$c na tela", c, VodLoadPolicy.httpStatus(tela))
            assertEquals(2004, tela.errorCode)
            // duas camadas
            val fundo = ExoPlaybackException.createForSource(IOException("hls", IOException("segmento", e)),
                PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS)
            assertEquals("$c fundo", c, VodLoadPolicy.httpStatus(fundo))
        }
    }

    @Test fun sem_resposta_http_nao_tem_status() {
        assertNull(VodLoadPolicy.httpStatus(null))
        assertNull(VodLoadPolicy.httpStatus(IOException("sem rede")))
        assertNull(VodLoadPolicy.httpStatus(HttpDataSource.InvalidContentTypeException("text/html", spec)))
        assertNull(VodLoadPolicy.httpStatus(ExoPlaybackException.createForSource(IOException("tempo"),
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT)))
        // corrente sem fim (causa que aponta para si mesma em volta): para e não trava
        val a = IOException("a"); val b = IOException("b", a); a.initCause(b)
        assertNull(VodLoadPolicy.httpStatus(a))
    }

    // ---------------------------------------------------------------- as tentativas do Media3

    @Test fun antes_de_tocar_404_e_410_nao_sao_pedidos_de_novo() {
        for (c in listOf(404, 410)) {
            assertEquals("$c", C.TIME_UNSET, espera(resposta(c), tocou = false))
            assertEquals("$c em IOException", C.TIME_UNSET, espera(IOException("carga", resposta(c)), tocou = false))
            assertEquals("$c 1a vez", C.TIME_UNSET, espera(resposta(c), tocou = false, vezes = 1))
        }
    }

    @Test fun tocando_404_de_um_segmento_segue_as_tentativas_do_media3() {
        for (c in listOf(404, 410)) {
            assertNotEquals("$c", C.TIME_UNSET, espera(resposta(c), tocou = true))
            assertNotEquals("$c em IOException", C.TIME_UNSET, espera(IOException("segmento", resposta(c)), tocou = true))
            // e a tela também tenta (as 3 de sempre), com a causa de servidor
            val d = PlaybackFailure.decide(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, VodLoadPolicy.httpStatus(resposta(c)), 1, started = true)
            assertEquals(2_000L, d.retryInMs)
            assertEquals(PlaybackFailure.Kind.SERVER, d.kind)
        }
    }

    @Test fun conta_recusada_401_e_512_nao_e_pedida_de_novo_nunca() {
        for (c in listOf(401, 512)) for (tocou in listOf(false, true))
            assertEquals("$c tocou=$tocou", C.TIME_UNSET, espera(resposta(c), tocou))
    }

    @Test fun limite_de_telas_e_erro_do_servidor_seguem_as_tentativas() {
        for (c in listOf(403, 458, 500, 502, 503)) for (tocou in listOf(false, true))
            assertNotEquals("$c tocou=$tocou", C.TIME_UNSET, espera(resposta(c), tocou))
        // sem resposta HTTP (queda de rede): as tentativas de sempre do Media3
        for (tocou in listOf(false, true)) assertNotEquals(C.TIME_UNSET, espera(IOException("sem rede"), tocou))
    }

    @Test fun sem_sinal_de_tocou_vale_o_antes_de_tocar() {
        assertEquals(C.TIME_UNSET, VodLoadPolicy().getRetryDelayMsFor(info(resposta(404))))
        // o sinal é lido a cada erro (a tela liga no STATE_READY, com o mesmo player)
        var tocou = false
        val p = VodLoadPolicy { tocou }
        assertEquals(C.TIME_UNSET, p.getRetryDelayMsFor(info(resposta(404))))
        tocou = true
        assertNotEquals(C.TIME_UNSET, p.getRetryDelayMsFor(info(resposta(404))))
    }

    /**
     * Caça r29: refazer o player no meio do filme (voz mais clara, volume parecido, atraso do áudio) não esquece que ele já
     * tocou. Antes o tocar() zerava o jaTocou e um 404 passageiro do segmento HLS até o READY virava "o vídeo não existe".
     * O player é uma Activity com media3 (sem Robolectric para ela aqui): a regra pura é a de cima, e o caminho, pelo código.
     */
    @Test fun refazer_no_meio_do_filme_mantem_o_ja_tocou() {
        val vod = CodeSource.file("VodActivity.kt").readText()
        val tocar = vod.substring(vod.indexOf("internal fun tocar(")).lineSequence().take(12).joinToString("\n")
        org.junit.Assert.assertTrue(tocar, tocar.startsWith("internal fun tocar(reabrir: Boolean = false)"))
        org.junit.Assert.assertTrue("só a abertura zera o jaTocou: $tocar", tocar.contains("if (!reabrir) jaTocou = false"))
        org.junit.Assert.assertFalse("nada zera o jaTocou sem olhar o reabrir", Regex("""(?m)^\s*jaTocou = false""").containsMatchIn(vod))
        val refazer = vod.substring(vod.indexOf("internal fun refazerPlayer()")).lineSequence().take(6).joinToString("\n")
        org.junit.Assert.assertTrue(refazer, refazer.contains("tocar(reabrir = true)"))
        val som = CodeSource.file("VodSkipAndSync.kt").readText().let { it.substring(it.indexOf("internal fun VodActivity.alternarSom(")) }
            .lineSequence().take(14).joinToString("\n")
        org.junit.Assert.assertTrue("a troca do som refaz pelo refazerPlayer: $som", som.contains("refazerPlayer()"))
        org.junit.Assert.assertFalse(som, som.contains("tocar()"))
    }
}
