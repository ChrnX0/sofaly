package br.paulo.tvlauncher

import br.paulo.tvlauncher.home.BarraIlha
import br.paulo.tvlauncher.panel.HiddenApps
import br.paulo.tvlauncher.panel.PapeisPainel.Papel
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** App escondido pelo dono não chega à família nem ao convidado, por nenhuma rota do painel. */
class HiddenAppsTest {
    private val hidden: (String) -> Boolean = { it == "secret.app" }
    private val others = listOf(Papel.FAMILIA, Papel.CONVIDADO)

    private fun apps() = JSONArray()
        .put(JSONObject().put("pacote", "open.app").put("oculto", false))
        .put(JSONObject().put("pacote", "secret.app").put("oculto", true))

    @Test fun theListHasNoHiddenAppForFamilyAndGuest() {
        for (role in others) {
            val list = HiddenApps.list(role, apps(), hidden)
            assertEquals("$role", 1, list.length())
            assertEquals("open.app", list.getJSONObject(0).getString("pacote"))
        }
        val owner = HiddenApps.list(Papel.DONO, apps(), hidden)
        assertEquals(2, owner.length())
        assertTrue("o dono segue vendo a marca, para mostrar de volta", owner.getJSONObject(1).getBoolean("oculto"))
    }

    @Test fun directRoutesNameTheHiddenApp() {
        for (action in listOf("icone", "ficha", "abrir")) assertEquals("secret.app", HiddenApps.appIn("/api/apps/secret.app/$action", null))
        assertEquals("secret.app", HiddenApps.appIn("/api/today/open", "app:secret.app"))
        assertNull(HiddenApps.appIn("/api/today/open", "tv"))
        assertNull(HiddenApps.appIn("/api/apps", null))
        for (role in others) assertFalse(HiddenApps.canSee(role, "secret.app", hidden))
        assertTrue(HiddenApps.canSee(Papel.DONO, "secret.app", hidden))
    }

    @Test fun usageTimeAndNowPlayingFollowTheSameRule() {
        val minutes = JSONObject().put("open.app", 3).put("secret.app", 40)
        val now = JSONObject().put("ligado", true).put("pacote", "secret.app").put("titulo", "x")
        for (role in others) {
            assertEquals(listOf("open.app"), HiddenApps.usage(role, minutes, hidden).keys().asSequence().toList())
            val shown = HiddenApps.playing(role, now, hidden)
            assertTrue(shown.getBoolean("nada"))
            assertFalse(shown.has("titulo") || shown.has("pacote"))
        }
        assertEquals(2, HiddenApps.usage(Papel.DONO, minutes, hidden).length())
        assertEquals("x", HiddenApps.playing(Papel.DONO, now, hidden).getString("titulo"))
    }

    private fun islandFor(playingHidden: Boolean): List<String> {
        val items = JSONArray()
        for (kind in listOf("tocando", "timer", "resumo", "sofy")) items.put(JSONObject().put("tipo", kind))
        val today = JSONObject().put("island", JSONObject().put("itens", items))
        HiddenApps.trimIsland(today, playingHidden)
        val out = today.getJSONObject("island").getJSONArray("itens")
        return (0 until out.length()).map { out.getJSONObject(it).getString("tipo") }
    }

    @Test fun theIslandLosesWhatNamesApps() {
        assertEquals(listOf("timer"), islandFor(playingHidden = true))
        assertEquals(listOf("tocando", "timer"), islandFor(playingHidden = false))
    }

    /** Tipo novo na ilha: se o texto cita app, entra em [HiddenApps.ISLAND_OWNER_ONLY] (ou é filtrado pelo pacote). */
    @Test fun everyIslandKindWasCheckedForAppNames() {
        val checked = setOf("sem_internet", "campainha", "servico_fora", "timer", "alarme", "lembrete", "voltar", "comeca",
            "tocando", "sofy", "recado", "lembrete_casa", "agenda", "clima", "aniversario", "jogo", "vencimento",
            "contagem", "ceu", "sol", "resumo", "amanha")
        assertEquals(checked, BarraIlha.Tipo.entries.map { it.name.lowercase() }.toSet())
    }

    /** Rota nova para família ou convidado: decidir aqui se ela entrega dado de app; se entrega, passar pelo HiddenApps. */
    @Test fun everyRoleRouteWasCheckedForAppData() {
        val routes = Regex(""""((?:GET|POST) [^"]+)"""").findAll(CodeSource.file("PapeisPainel.kt").readText())
            .map { it.groupValues[1] }.toSet()
        val withAppData = setOf("GET /api/apps", "GET /api/uso", "GET /api/extras/tocando", "POST /api/extras/tocando",
            "GET /api/extras/tocando/capa", "GET /api/today", "POST /api/today/open", "GET icone", "POST abrir", "GET ficha")
        // Sem dado de app: teclas e texto (um controle remoto), clima e recados. A foto da tela mostra o que a TV mostra.
        val without = setOf("POST /api/tela/tecla", "POST /api/tela/texto", "GET /api/clima", "GET /api/tela/foto",
            "POST /api/recado", "POST /api/extras/recado-foto")
        assertEquals(withAppData + without, routes)
        val server = CodeSource.file("PanelRoutes.kt").readText()
        for (call in listOf("HiddenApps.appIn(", "HiddenApps.list(", "HiddenApps.usage(", "HiddenApps.playing(", "HiddenApps.trimIsland(", "currentPackage(app)",
            "visibleTo(token)", "\"sem capa\"")) assertTrue(call, call in server)
    }
}
