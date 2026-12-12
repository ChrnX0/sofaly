package br.paulo.tvlauncher

import android.content.Context
import android.view.KeyEvent
import br.paulo.tvlauncher.input.RemapTeclas
import br.paulo.tvlauncher.panel.PanelRemoteKeys
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class PanelRemoteKeysTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()

    private fun falha(bloco: () -> Unit) {
        try {
            bloco()
            org.junit.Assert.fail("esperava IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
        }
    }

    @Test fun estadoListaOs16BotoesLivres() {
        val st = PanelRemoteKeys.state(ctx)
        val teclas = st.getJSONArray("teclas")
        assertEquals(RemapTeclas.APP.size + RemapTeclas.CORES.size + RemapTeclas.NUMEROS.size, teclas.length())
        assertTrue(st.has("cenas"))
        assertTrue(st.has("rotulosApps"))

        val netflix = (0 until teclas.length()).map { teclas.getJSONObject(it) }
            .first { it.getInt("codigo") == KeyEvent.KEYCODE_BUTTON_4 }
        assertEquals("Netflix", netflix.getString("nome"))
        assertFalse(netflix.getBoolean("soNaHome"))

        val vermelho = (0 until teclas.length()).map { teclas.getJSONObject(it) }
            .first { it.getInt("codigo") == KeyEvent.KEYCODE_PROG_RED }
        assertEquals("Vermelha", vermelho.getString("nome"))
        assertTrue(vermelho.getBoolean("soNaHome"))
    }

    @Test fun salvaNosQuatroGestosELimpa() {
        val r = PanelRemoteKeys.save(ctx, JSONObject()
            .put("tecla", KeyEvent.KEYCODE_PROG_RED)
            .put("gestos", JSONObject()
                .put("toque", "app:com.exemplo.cinema")
                .put("segurar", "cena:Boa noite")
                .put("duplo", "app:com.exemplo.musica")
                .put("triplo", "")))
        assertTrue(r.getBoolean("ok"))

        val salvo = RemapTeclas.da(ctx, KeyEvent.KEYCODE_PROG_RED)
        assertEquals("app:com.exemplo.cinema", salvo[RemapTeclas.Gesto.TOQUE])
        assertEquals("cena:Boa noite", salvo[RemapTeclas.Gesto.SEGURAR])
        assertEquals("app:com.exemplo.musica", salvo[RemapTeclas.Gesto.DUPLO])
        assertFalse(RemapTeclas.Gesto.TRIPLO in salvo)

        val st = PanelRemoteKeys.state(ctx)
        assertEquals("com.exemplo.cinema", st.getJSONObject("rotulosApps").getString("com.exemplo.cinema"))

        PanelRemoteKeys.save(ctx, JSONObject()
            .put("tecla", KeyEvent.KEYCODE_PROG_RED)
            .put("gestos", JSONObject()))
        assertTrue(RemapTeclas.da(ctx, KeyEvent.KEYCODE_PROG_RED).isEmpty())
    }

    @Test fun rejeitaTeclaReservadaOuAtalhoInvalido() {
        falha { PanelRemoteKeys.save(ctx, JSONObject().put("tecla", KeyEvent.KEYCODE_BACK).put("gestos", JSONObject())) }
        falha { PanelRemoteKeys.save(ctx, JSONObject().put("tecla", KeyEvent.KEYCODE_DPAD_CENTER).put("gestos", JSONObject())) }
        falha { PanelRemoteKeys.save(ctx, JSONObject().put("tecla", KeyEvent.KEYCODE_PROG_BLUE)) }
        falha {
            PanelRemoteKeys.save(ctx, JSONObject()
                .put("tecla", KeyEvent.KEYCODE_PROG_BLUE)
                .put("gestos", JSONObject().put("toque", "shell:reboot")))
        }
        falha {
            PanelRemoteKeys.save(ctx, JSONObject()
                .put("tecla", KeyEvent.KEYCODE_PROG_BLUE)
                .put("gestos", JSONObject().put("segurar", "cena:../x")))
        }
    }
}
