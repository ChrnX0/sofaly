package br.paulo.tvlauncher

import android.content.Context
import br.paulo.tvlauncher.panel.PainelStorage
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * Painel web: Pendrive e armazenamento ([PainelStorage]). Confere PIN obrigatório nas escritas (/copiar, /compartilhado,
 * /formatar), validação de disco/uuid/conta e estado seguro sem shell.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class PanelStorageTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()

    @Test fun escritasExigemPin() {
        val c1 = PainelStorage.rotear(ctx, "POST", "/copiar", JSONObject().put("disco", "disk:8,0").put("contaId", "a"), false, "127.0.0.1")!!
        assertEquals(403, c1.first)
        assertTrue(c1.second.optBoolean("precisaPin"))

        val c2 = PainelStorage.rotear(ctx, "POST", "/compartilhado", JSONObject().put("uuid", "1234-ABCD"), false, "127.0.0.1")!!
        assertEquals(403, c2.first)
        assertTrue(c2.second.optBoolean("precisaPin"))

        val c3 = PainelStorage.rotear(ctx, "POST", "/formatar", JSONObject().put("disco", "disk:8,0").put("modo", "MISTO").put("comum", 25), false, "127.0.0.1")!!
        assertEquals(403, c3.first)
    }

    @Test fun validaDiscoUuidEConta() {
        val m = PainelStorage.rotear(ctx, "POST", "/medir", JSONObject().put("disco", "ruim; rm -rf /"), true, "127.0.0.1")!!
        assertEquals(422, m.first)

        val i = PainelStorage.rotear(ctx, "POST", "/inspecionar", JSONObject().put("disco", "../etc"), true, "127.0.0.1")!!
        assertEquals(422, i.first)

        val cBadDisk = PainelStorage.rotear(ctx, "POST", "/copiar", JSONObject().put("disco", "invalido").put("contaId", "x"), true, "127.0.0.1")!!
        assertEquals(422, cBadDisk.first)

        val cNoDest = PainelStorage.rotear(ctx, "POST", "/copiar", JSONObject().put("disco", "disk:8,0").put("contaId", "inexistente"), true, "127.0.0.1")!!
        assertEquals(404, cNoDest.first)

        val uBad = PainelStorage.rotear(ctx, "POST", "/compartilhado", JSONObject().put("uuid", "uuid ruim; ls"), true, "127.0.0.1")!!
        assertEquals(422, uBad.first)

        val fBadPct = PainelStorage.rotear(ctx, "POST", "/formatar", JSONObject().put("disco", "disk:8,0").put("modo", "MISTO").put("comum", 5), true, "127.0.0.1")!!
        assertEquals(422, fBadPct.first)

        assertNull(PainelStorage.rotear(ctx, "GET", "/inexistente", null, true, "127.0.0.1"))
    }

    @Test fun estadoSemShellContinuaSeguro() {
        val r = PainelStorage.rotear(ctx, "GET", "", null, false, "127.0.0.1")
        assertNotNull(r)
        assertEquals(200, r!!.first)
        assertFalse(r.second.getBoolean("shell"))
        assertTrue(r.second.isNull("progresso"))
    }
}
