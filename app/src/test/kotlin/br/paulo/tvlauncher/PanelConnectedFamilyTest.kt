package br.paulo.tvlauncher

import android.content.Context
import br.paulo.tvlauncher.family.FamiliaConectada
import br.paulo.tvlauncher.family.RecadoVideo
import br.paulo.tvlauncher.network.EntreTvs
import br.paulo.tvlauncher.panel.PanelConnectedFamily
import br.paulo.tvlauncher.settings.Planos
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import java.io.File

/**
 * Painel web: Família conectada ([PanelConnectedFamily]). Confere PIN em todas as escritas, ligar/trocar/desligar link,
 * validade (0/7/30 dias), recados em vídeo (opt-in e apagar) e TVs da família.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class PanelConnectedFamilyTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()

    @Before fun preparar() {
        FamiliaConectada.desligar(ctx)
        FamiliaConectada.definirValidade(ctx, 0)
        RecadoVideo.definirAceita(ctx, false)
        EntreTvs.definir(ctx, false)
    }

    @Test fun escritasExigemPin() {
        assertEquals(403, PanelConnectedFamily.toggle(ctx, JSONObject().put("on", true), elevated = false, ip = "127.0.0.1").first)
        assertTrue(PanelConnectedFamily.toggle(ctx, JSONObject().put("on", true), elevated = false, ip = "127.0.0.1").second.optBoolean("precisaPin"))
        assertEquals(403, PanelConnectedFamily.rotate(ctx, elevated = false, ip = "127.0.0.1").first)
        assertEquals(403, PanelConnectedFamily.expiry(ctx, JSONObject().put("days", 7), elevated = false, ip = "127.0.0.1").first)
        assertEquals(403, PanelConnectedFamily.acceptVideos(ctx, JSONObject().put("accept", true), elevated = false, ip = "127.0.0.1").first)
        assertEquals(403, PanelConnectedFamily.deleteVideo(ctx, JSONObject().put("file", "v-20261211-120000-abcdef12.mp4"), elevated = false, ip = "127.0.0.1").first)
        assertEquals(403, PanelConnectedFamily.setTvs(ctx, JSONObject().put("on", true), elevated = false, ip = "127.0.0.1").first)
    }

    @Test fun ligarTrocarEDesligarLink() {
        assertFalse(PanelConnectedFamily.state(ctx).getBoolean("on"))
        val (c1, s1) = PanelConnectedFamily.toggle(ctx, JSONObject().put("on", true), elevated = true, ip = "127.0.0.1")
        assertEquals(200, c1)
        assertTrue(s1.getBoolean("on"))
        val t1 = FamiliaConectada.token(ctx)
        assertNotNull(t1)

        val (c2, _) = PanelConnectedFamily.rotate(ctx, elevated = true, ip = "127.0.0.1")
        assertEquals(200, c2)
        val t2 = FamiliaConectada.token(ctx)
        assertNotNull(t2)
        assertNotEquals("trocar o link gera novo token", t1, t2)

        val (c3, s3) = PanelConnectedFamily.toggle(ctx, JSONObject().put("on", false), elevated = true, ip = "127.0.0.1")
        assertEquals(200, c3)
        assertFalse(s3.getBoolean("on"))
        assertNull(FamiliaConectada.token(ctx))
    }

    @Test fun validadeAceitaSoOsValoresDaTv() {
        assertEquals(400, PanelConnectedFamily.expiry(ctx, JSONObject().put("days", 15), elevated = true, ip = "127.0.0.1").first)
        val (c7, s7) = PanelConnectedFamily.expiry(ctx, JSONObject().put("days", 7), elevated = true, ip = "127.0.0.1")
        assertEquals(200, c7)
        assertEquals(7, s7.getInt("expiryDays"))
        val (c30, s30) = PanelConnectedFamily.expiry(ctx, JSONObject().put("days", 30), elevated = true, ip = "127.0.0.1")
        assertEquals(200, c30)
        assertEquals(30, s30.getInt("expiryDays"))
    }

    @Test fun videosETvsDaFamilia() {
        val (cv, sv) = PanelConnectedFamily.acceptVideos(ctx, JSONObject().put("accept", true), elevated = true, ip = "127.0.0.1")
        assertEquals(200, cv)
        assertTrue(sv.getBoolean("acceptVideos"))

        val (ct, st) = PanelConnectedFamily.setTvs(ctx, JSONObject().put("on", true), elevated = true, ip = "127.0.0.1")
        assertEquals(200, ct)
        assertTrue(st.getBoolean("tvs"))

        // Vídeo inexistente ou nome inválido devolve 404
        assertEquals(404, PanelConnectedFamily.deleteVideo(ctx, JSONObject().put("file", "../hack.mp4"), elevated = true, ip = "127.0.0.1").first)
        assertEquals(404, PanelConnectedFamily.playVideo(ctx, JSONObject().put("file", "v-20261211-120000-abcdef12.mp4"), ip = "127.0.0.1").first)

        // Cria um vídeo válido na pasta e nas prefs e apaga pelo painel
        val dir = RecadoVideo.pasta(ctx)!!
        val nome = "v-20261211-120000-abcdef12.mp4"
        File(dir, nome).writeBytes(ByteArray(32))
        ctx.getSharedPreferences("familia_video", Context.MODE_PRIVATE).edit().putString(
            "lista",
            """[{"a":"$nome","q":"Ana","t":"Oi","w":1765454400000,"b":32,"v":false}]"""
        ).commit()
        assertEquals(1, PanelConnectedFamily.state(ctx).getJSONArray("videos").length())
        val (cd, sd) = PanelConnectedFamily.deleteVideo(ctx, JSONObject().put("file", nome), elevated = true, ip = "127.0.0.1")
        assertEquals(200, cd)
        assertEquals(0, sd.getJSONArray("videos").length())
        assertFalse(File(dir, nome).exists())
    }

    @Test fun jsonInvalidoDevolve400() {
        assertEquals(400, PanelConnectedFamily.toggle(ctx, null, elevated = true, ip = "127.0.0.1").first)
        assertEquals(400, PanelConnectedFamily.toggle(ctx, JSONObject(), elevated = true, ip = "127.0.0.1").first)
        assertEquals(400, PanelConnectedFamily.acceptVideos(ctx, JSONObject(), elevated = true, ip = "127.0.0.1").first)
        assertEquals(400, PanelConnectedFamily.setTvs(ctx, JSONObject(), elevated = true, ip = "127.0.0.1").first)
        assertEquals(400, PanelConnectedFamily.expiry(ctx, null, elevated = true, ip = "127.0.0.1").first)
        assertFalse(Planos.permite(Planos.Plano.BASICO, Planos.Recurso.FAMILIA_LINK))
        assertTrue(Planos.permite(Planos.Plano.PRO, Planos.Recurso.FAMILIA_LINK))
    }
}
