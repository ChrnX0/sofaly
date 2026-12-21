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

/** Pílula da HOME que falha some, mas o motivo tem que ficar no log (antes o getOrNull() engolia tudo, #2199). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class PilulaFalhaLogTest {
    @Before fun limpa() { ShadowLog.clear() }

    @Test fun falhaVaiParaOLogEOResultadoNaoMuda() {
        val texto: String? = runCatching<String> { error("arquivo ilegível") }.logarPilula("vencimento").getOrNull()
        assertNull(texto)
        val avisos = ShadowLog.getLogs().filter { it.type == Log.WARN && it.tag == "TvLauncher.Pilulas" }
        assertEquals(1, avisos.size)
        assertTrue(avisos[0].msg, "vencimento" in avisos[0].msg && "IllegalStateException" in avisos[0].msg)
    }

    @Test fun sucessoNaoLogaNada() {
        assertEquals("hoje", runCatching { "hoje" }.logarPilula("vencimento").getOrNull())
        assertTrue(ShadowLog.getLogs().none { it.tag == "TvLauncher.Pilulas" })
    }
}
