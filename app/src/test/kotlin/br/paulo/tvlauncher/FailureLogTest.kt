package br.paulo.tvlauncher

import android.util.Log
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowLog

/** Fonte da ilha que falha some da tela, mas o motivo fica no log; o que aparece na tela não muda (#2199, lote 2). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class FailureLogTest {
    @Before fun limpa() { ShadowLog.clear() }

    @Test fun failureIsLoggedAndResultKept() {
        val texto: String? = runCatching<String> { error("agenda ilegível") }.logFailure("TvLauncher.Teste", "agenda").getOrNull()
        assertNull(texto)
        val padrao = runCatching<Boolean> { error("x") }.logFailure("TvLauncher.Teste", "visita").getOrDefault(false)
        assertEquals(false, padrao)
        val avisos = ShadowLog.getLogs().filter { it.type == Log.WARN && it.tag == "TvLauncher.Teste" }
        assertEquals(2, avisos.size)
        assertTrue(avisos[0].msg, "agenda" in avisos[0].msg && "IllegalStateException" in avisos[0].msg)
    }

    /** O org.json do Android repete o texto inteiro na mensagem: com senha dentro, ela ia para o logcat. */
    @Test fun brokenJsonNeverLogsItsContent() {
        runCatching { org.json.JSONObject("{\"url\":\"https://u:SENHA@exemplo.com/feed?token=ABC123\"") }
            .logFailure("TvLauncher.Teste", "assinaturas")
        val aviso = ShadowLog.getLogs().single { it.tag == "TvLauncher.Teste" }
        assertTrue(aviso.msg, "JSONException" in aviso.msg)
        assertTrue(aviso.msg, "SENHA" !in aviso.msg && "ABC123" !in aviso.msg && "exemplo.com" !in aviso.msg)
    }

    @Test fun successLogsNothing() {
        assertEquals("ok", runCatching { "ok" }.logFailure("TvLauncher.Teste", "agenda").getOrNull())
        assertTrue(ShadowLog.getLogs().none { it.tag == "TvLauncher.Teste" })
    }
}
