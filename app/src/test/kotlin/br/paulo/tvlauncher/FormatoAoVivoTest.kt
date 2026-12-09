package br.paulo.tvlauncher

import org.robolectric.RuntimeEnvironment
import br.paulo.tvlauncher.player.FormatoAoVivo
import br.paulo.tvlauncher.player.Xtream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * Sala, 07/12/2026: o provedor novo dá 403 no .ts e 200 no .m3u8 do mesmo canal. O formato muda sozinho: pelo login da
 * conta (allowed_output_formats sem ts) ou pelo 403 do .ts. Anotado, o servidor inteiro abre em .m3u8.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class FormatoAoVivoTest {
    private val ts = "http://srv.exemplo:8080/live/user/p%40ss/123.ts"

    @Test fun paraHls_trocaSoOTsDePainelXtream() {
        assertEquals("http://srv.exemplo:8080/live/user/p%40ss/123.m3u8", FormatoAoVivo.paraHls(ts))
        assertNull("já é HLS", FormatoAoVivo.paraHls("http://srv.exemplo:8080/live/user/p%40ss/123.m3u8"))
        assertNull("lista M3U comum não é mexida", FormatoAoVivo.paraHls("http://cdn.exemplo/canal1.ts"))
        assertNull("sem /live/ não é o padrão do painel", FormatoAoVivo.paraHls("http://srv.exemplo:8080/user/pass/123.ts"))
    }

    @Test fun soHls_so_quandoOLoginTiraOTs() {
        assertTrue(Xtream.soHls(listOf("m3u8")))
        assertFalse(Xtream.soHls(listOf("m3u8", "ts")))
        assertFalse("não informado", Xtream.soHls(emptyList()))
        assertFalse(Xtream.soHls(listOf("rtmp")))
    }

    @Test fun lerSituacao_leOsFormatosPermitidos() {
        val j = """{"user_info":{"auth":1,"status":"Active","allowed_output_formats":["m3u8"]}}"""
        assertEquals(listOf("m3u8"), Xtream.lerSituacao(j)!!.formatos)
        assertEquals(emptyList<String>(), Xtream.lerSituacao("""{"user_info":{"auth":1,"status":"Active"}}""")!!.formatos)
    }

    @Test fun anotado_oServidorInteiroAbreEmHls_eOutroServidorNao() {
        val ctx = RuntimeEnvironment.getApplication()
        assertEquals(ts, FormatoAoVivo.aplicar(ctx, ts))
        FormatoAoVivo.lembrarHls(ctx, ts)
        assertEquals("http://srv.exemplo:8080/live/user/p%40ss/123.m3u8", FormatoAoVivo.aplicar(ctx, ts))
        assertEquals("http://srv.exemplo:8080/live/user/p%40ss/999.m3u8", FormatoAoVivo.aplicar(ctx, "http://srv.exemplo:8080/live/user/p%40ss/999.ts"))
        val outro = "http://outro.exemplo:8080/live/user/p%40ss/123.ts"
        assertEquals(outro, FormatoAoVivo.aplicar(ctx, outro))
        assertEquals("lista comum nunca muda", "http://srv.exemplo/x.ts", FormatoAoVivo.aplicar(ctx, "http://srv.exemplo/x.ts"))
    }

    @Test fun aTelaTrocaDeFormatoNoPrimeiro403_umaVezPorCanal_eToca_oFormatoAnotado() {
        val f = CodeSource.file("PlayerActivity.kt").readText()
        val erro = CodeSource.file("PlayerLiveEvents.kt").readText().substringAfter("override fun onPlayerError(").substringBefore("// Mesmo canal em outra variante")
        assertTrue(erro.contains("FormatoAoVivo.paraHls("))
        assertTrue("uma vez por canal", erro.contains("hlsTentado.add(c.id)"))
        assertTrue("anota o servidor", erro.contains("FormatoAoVivo.lembrarHls("))
        assertTrue("a troca vem antes da espera de 60 s", erro.indexOf("FormatoAoVivo.paraHls(") < erro.indexOf("LiveRecusa.ESPERA_MS"))
        assertTrue("o que toca passa pelo formato anotado", f.contains("FormatoAoVivo.aplicar(this, url)"))
    }

    @Test fun cabecalhoQueNaoEHls_vemNaCorrenteDeCausas() {
        val causa = androidx.media3.common.ParserException.createForMalformedContainer("Input does not start with the #EXTM3U header.", null)
        val erro = RuntimeException("Source error", causa)
        assertTrue(FormatoAoVivo.cabecalhoNaoEHls(erro))
        assertFalse(FormatoAoVivo.cabecalhoNaoEHls(RuntimeException("Response code: 403")))
        assertFalse(FormatoAoVivo.cabecalhoNaoEHls(null))
    }

    @Test fun servidorQueEntregaTsNoM3u8_ficaAnotadoSoPeloHost() {
        val ctx = RuntimeEnvironment.getApplication()
        val m = "http://proxy.exemplo:80/live/user/p%40ss/123.m3u8"
        assertFalse(FormatoAoVivo.tsDireto(ctx, m))
        FormatoAoVivo.lembrarTsDireto(ctx, m)
        assertTrue(FormatoAoVivo.tsDireto(ctx, "http://proxy.exemplo:80/live/user/p%40ss/999.m3u8"))
        assertFalse(FormatoAoVivo.tsDireto(ctx, "http://outro.exemplo/live/u/p/1.m3u8"))
        val pref = ctx.getSharedPreferences(br.paulo.tvlauncher.Prefs.PLAYER, android.content.Context.MODE_PRIVATE).all.keys
        assertTrue(pref.none { it.contains("user") || it.contains("p%40ss") })
    }

    @Test fun aTelaToca_deNovoComoTs_quandoOM3u8NaoTemCabecalho() {
        val f = CodeSource.file("PlayerActivity.kt").readText()
        val erro = CodeSource.file("PlayerLiveEvents.kt").readText().substringAfter("override fun onPlayerError(").substringBefore("// Mesmo canal em outra variante")
        assertTrue(erro.contains("FormatoAoVivo.cabecalhoNaoEHls(erro)"))
        assertTrue("antes da regra do 403", erro.indexOf("cabecalhoNaoEHls") < erro.indexOf("LiveRecusa.recusa("))
        assertTrue("uma vez por servidor", erro.contains("!FormatoAoVivo.tsDireto("))
        assertTrue("sem mime de HLS: TS", f.contains("if (FormatoAoVivo.tsDireto(this@PlayerActivity, endereco)) setMimeType(MimeTypes.VIDEO_MP2T)"))
    }

    @Test fun tsDiretoAnotadoPorEngano_seDesfaz_eOExtratorQueNaoLeVemDaCorrente() {
        val c = RuntimeEnvironment.getApplication()
        val u = "http://glb.exemplo/live/u/s/1.m3u8"
        FormatoAoVivo.lembrarTsDireto(c, u)
        assertTrue(FormatoAoVivo.tsDireto(c, u))
        FormatoAoVivo.esquecerTsDireto(c, u)
        assertFalse(FormatoAoVivo.tsDireto(c, u))
        val erro = RuntimeException("x", IllegalStateException("None of the available extractors (a, b) could read the stream."))
        assertTrue(FormatoAoVivo.extratorNaoLe(erro))
        assertFalse(FormatoAoVivo.extratorNaoLe(RuntimeException("timeout")))
        val f = CodeSource.file("PlayerLiveEvents.kt").readText()
        assertTrue(f.contains("esquecerTsDireto(this@ouvinteDoPlayer, aberto)"))
    }
}
