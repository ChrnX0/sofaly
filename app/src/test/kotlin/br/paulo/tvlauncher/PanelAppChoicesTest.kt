package br.paulo.tvlauncher

import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.ResolveInfo
import br.paulo.tvlauncher.family.ModoHospede
import br.paulo.tvlauncher.family.ModoVisita
import br.paulo.tvlauncher.games.JogosTv
import br.paulo.tvlauncher.home.Organizacao
import br.paulo.tvlauncher.panel.PanelAppChoices
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * Painel web: listas de apps por modo ([PanelAppChoices]), a mesma função da AppsEscolhaActivity nos 5 modos:
 * ocultos na tela inicial, modo visita, área Jogar, modo hóspede e delegar escopos do Device Owner.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class PanelAppChoicesTest {
    private val ctx get() = RuntimeEnvironment.getApplication()

    private fun registrarAppTv(pkg: String, label: String, sistema: Boolean = false) {
        val pm = Shadows.shadowOf(ctx.packageManager)
        val ai = ApplicationInfo().apply {
            packageName = pkg
            flags = if (sistema) ApplicationInfo.FLAG_SYSTEM else 0
        }
        val act = ActivityInfo().apply {
            packageName = pkg
            name = "$pkg.MainActivity"
            applicationInfo = ai
        }
        val ri = ResolveInfo().apply {
            activityInfo = act
            nonLocalizedLabel = label
        }
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
        pm.addResolveInfoForIntent(intent, ri)
    }

    @Test fun modoInvalidoEPacoteInvalidoRecusados() {
        val (codModo, _) = PanelAppChoices.state(ctx, "desconhecido")
        assertEquals(400, codModo)

        val (codPkg, _) = PanelAppChoices.toggle(ctx, JSONObject().put("mode", "hidden").put("pkg", "../mal"), elevated = true, ip = "127.0.0.1")
        assertEquals(400, codPkg)

        val (codProprio, _) = PanelAppChoices.toggle(ctx, JSONObject().put("mode", "hidden").put("pkg", ctx.packageName), elevated = true, ip = "127.0.0.1")
        assertEquals(400, codProprio)
    }

    @Test fun exigePinParaAlterarModosDeEscrita() {
        registrarAppTv("com.exemplo.filme", "Filme")
        val (cod, corpo) = PanelAppChoices.toggle(ctx, JSONObject().put("mode", "hidden").put("pkg", "com.exemplo.filme"), elevated = false, ip = "127.0.0.1")
        assertEquals(403, cod)
        assertTrue(corpo.optBoolean("precisaPin"))
    }

    /** A lista do navegador estava atrasada: o app já tinha sido marcado na TV. Pedir "marcar" não pode desmarcar. */
    @Test fun pedirOEstadoQueJaValeNaoInverte() {
        registrarAppTv("com.exemplo.filme", "Filme")
        for (mode in listOf("hidden", "visit", "games", "guest")) for (want in listOf(true, true, false, false)) {
            val (cod, r) = PanelAppChoices.toggle(ctx, JSONObject().put("mode", mode).put("pkg", "com.exemplo.filme").put("marked", want), elevated = true, ip = "127.0.0.1")
            assertEquals(200, cod)
            assertEquals("$mode $want", want, r.getJSONArray("apps").getJSONObject(0).getBoolean("marked"))
        }
    }

    @Test fun alternaOcultosVisitaJogosEHospedeEOrdenaComoNaTv() {
        registrarAppTv("com.exemplo.zebra", "Zebra")
        registrarAppTv("com.exemplo.alpha", "Alpha")

        // Ocultos da tela inicial: marcar Zebra coloca Zebra primeiro na ordem (marcados primeiro)
        val (c1, r1) = PanelAppChoices.toggle(ctx, JSONObject().put("mode", "hidden").put("pkg", "com.exemplo.zebra"), elevated = true, ip = "127.0.0.1")
        assertEquals(200, c1)
        assertTrue("com.exemplo.zebra" in Organizacao.ocultos(ctx))
        val apps1 = r1.getJSONArray("apps")
        assertEquals("com.exemplo.zebra", apps1.getJSONObject(0).getString("pkg"))
        assertTrue(apps1.getJSONObject(0).getBoolean("marked"))
        assertFalse(apps1.getJSONObject(1).getBoolean("marked"))

        // Desmarcar volta para a tela inicial
        PanelAppChoices.toggle(ctx, JSONObject().put("mode", "hidden").put("pkg", "com.exemplo.zebra"), elevated = true, ip = "127.0.0.1")
        assertFalse("com.exemplo.zebra" in Organizacao.ocultos(ctx))

        // Modo visita
        PanelAppChoices.toggle(ctx, JSONObject().put("mode", "visit").put("pkg", "com.exemplo.alpha"), elevated = true, ip = "127.0.0.1")
        assertTrue(ModoVisita.escondeNaVisita(ctx, "com.exemplo.alpha"))

        // Área Jogar
        val (cJ, rJ) = PanelAppChoices.toggle(ctx, JSONObject().put("mode", "games").put("pkg", "com.exemplo.zebra"), elevated = true, ip = "127.0.0.1")
        assertEquals(200, cJ)
        assertTrue(JogosTv.ehJogo(ctx, "com.exemplo.zebra"))
        assertEquals("com.exemplo.zebra", rJ.getJSONArray("apps").getJSONObject(0).getString("pkg"))

        // Modo hóspede
        PanelAppChoices.toggle(ctx, JSONObject().put("mode", "guest").put("pkg", "com.exemplo.alpha"), elevated = true, ip = "127.0.0.1")
        assertTrue(ModoHospede.marcado(ctx, "com.exemplo.alpha"))
    }

    @Test fun delegarSemDeviceOwnerRetornaIndisponivelE403() {
        registrarAppTv("com.exemplo.gestor", "Gestor")
        val (cEst, est) = PanelAppChoices.state(ctx, "delegate")
        assertEquals(200, cEst)
        assertFalse(est.getBoolean("delegateAvailable"))

        val (cPin, rPin) = PanelAppChoices.toggle(ctx, JSONObject().put("mode", "delegate").put("pkg", "com.exemplo.gestor"), elevated = false, ip = "127.0.0.1")
        assertEquals(403, cPin)
        assertTrue(rPin.optBoolean("precisaPin"))

        val (cSemDono, _) = PanelAppChoices.toggle(ctx, JSONObject().put("mode", "delegate").put("pkg", "com.exemplo.gestor"), elevated = true, ip = "127.0.0.1")
        assertEquals(403, cSemDono)
    }
}
