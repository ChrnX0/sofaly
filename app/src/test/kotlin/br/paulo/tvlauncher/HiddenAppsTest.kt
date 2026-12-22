package br.paulo.tvlauncher

import br.paulo.tvlauncher.family.RetrospectivaAno
import br.paulo.tvlauncher.home.BarraIlha
import br.paulo.tvlauncher.observer.ObserverCore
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

    private fun viewer(hiddenApps: Set<String>) = HiddenApps.Viewer({ it in hiddenApps }) { hiddenApps.isNotEmpty() }
    private val nothingHidden = viewer(emptySet())
    private val secretHidden = viewer(setOf("secret.app"))

    private val week = Retrospectiva.Resumo(0, 1, 90, listOf(
        Retrospectiva.App("Open", 60, "open.app"), Retrospectiva.App("Secret", 30, "secret.app")), null, null, null)
    private fun note(apps: List<String>) = ObserverCore.sofyNote(ObserverCore.Kind.APP_CRASHY, 1, ObserverCore.Step.SUGGESTS,
        listOf("Name", "3"), apps = apps)

    @Test fun familyWithNothingHiddenSeesEverything() {
        assertEquals(week, Retrospectiva.paraQuem(week, nothingHidden))
        assertTrue(nothingHidden.shows(note(listOf("secret.app")).apps))
        assertTrue(nothingHidden.shows(null))
    }

    @Test fun onlyWhatIsAboutTheHiddenAppGoes() {
        val shown = Retrospectiva.paraQuem(week, secretHidden)
        assertEquals(listOf("Open"), shown.apps.map { it.nome })
        assertEquals(90, shown.minutosTv)
        assertFalse(secretHidden.shows(note(listOf("secret.app")).apps))
        assertTrue(secretHidden.shows(note(listOf("open.app")).apps))
        assertTrue(secretHidden.shows(note(emptyList()).apps))
        val year = RetrospectivaAno.Ano(2026, 90, listOf("Open", "Secret"), null, 0, listOf("open.app", "secret.app"))
        assertEquals(listOf("Open"), RetrospectivaAno.paraQuem(year, secretHidden).apps)
    }

    /** Guardado antes de haver pacote: só some de quem não é o dono quando existe algum app escondido. */
    @Test fun oldEntriesWithoutPackageHideOnlyWhenSomethingIsHidden() {
        val old = week.copy(apps = listOf(Retrospectiva.App("Old", 10)))
        assertEquals(old, Retrospectiva.paraQuem(old, nothingHidden))
        assertTrue(Retrospectiva.paraQuem(old, secretHidden).apps.isEmpty())
        val stored = JSONArray(ObserverCore.toJson(listOf(note(listOf("open.app")))).toString())
        assertEquals(listOf("open.app"), ObserverCore.readNotes(stored.toString(), 2).single().apps)
        stored.getJSONObject(0).remove("apps")
        val legacy = ObserverCore.readNotes(stored.toString(), 2).single()
        assertNull(legacy.apps)
        assertFalse(secretHidden.shows(legacy.apps))
    }

    /** Recado que cita um app pelo nome ("nome") tem de levar o pacote junto. */
    @Test fun everyNoteThatNamesAnAppCarriesItsPackage() {
        for (file in listOf("SofyGuardTv.kt", "AppProfileTv.kt", "AppProfileSignals.kt", "SofyCommunityTv.kt", "SofyShareTv.kt")) {
            val calls = CodeSource.file(file).readLines().filter { "listOf(nome" in it }
            assertTrue(file, calls.isNotEmpty() && calls.all { "apps = listOf(" in it })
        }
    }

    /** Tipo novo na ilha: se o texto cita app, passa pelo [HiddenApps.Viewer] em SleepingIsland. */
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
        for (call in listOf("HiddenApps.appIn(", "HiddenApps.list(", "HiddenApps.usage(", "HiddenApps.playing(", "HiddenApps.viewer(app)", "currentPackage(app)",
            "visibleTo(token)", "\"sem capa\"")) assertTrue(call, call in server)
    }
}
