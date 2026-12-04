package br.paulo.tvlauncher

import br.paulo.tvlauncher.alarm.NoiteCasa
import br.paulo.tvlauncher.panel.PainelExtras
import br.paulo.tvlauncher.settings.Extras
import br.paulo.tvlauncher.settings.FiltroNoturno
import java.io.File
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * Noite da casa no painel (caça 03/12/2026). A rota /api/extras/noite existia sem nenhum campo no painel, e o cartão do
 * filtro noturno sempre manda início e fim: o servidor gravava os dois como ajuste próprio e o filtro deixava de seguir a
 * noite da casa para sempre, sem aviso. Agora o filtro igual à noite volta a segui-la (a mesma regra da TV,
 * NoiteCasa.proprio) e o painel tem o cartão Noite da casa em Tela e energia.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class PanelHouseNightTest {
    private val ctx get() = RuntimeEnvironment.getApplication()

    @Before fun prepare() { AppContext.app = ctx }
    @After fun clean() { Extras.prefs(ctx).edit().clear().commit() }

    private fun post(route: String, body: JSONObject) =
        PainelExtras.rotear(ctx, "POST", route, body, emptyMap(), elevada = false, ip = "192.168.1.20")!!

    private fun minutes(h: Int, m: Int = 0) = h * 60 + m

    @Test fun filterSavedWithTheHouseNightKeepsFollowingIt() {
        assertEquals(200, post("noite", JSONObject().put("inicio", minutes(22)).put("fim", minutes(6))).first)
        // O cartão do filtro manda os três campos, com o horário que leu (o da noite): só a força mudou.
        assertEquals(200, post("filtro", JSONObject().put("inicio", minutes(22)).put("fim", minutes(6)).put("forca", 60)).first)
        assertFalse("início igual à noite não vira ajuste próprio", Extras.prefs(ctx).contains(FiltroNoturno.CHAVE_INICIO))
        assertFalse("fim igual à noite não vira ajuste próprio", Extras.prefs(ctx).contains(FiltroNoturno.CHAVE_FIM))
        // A noite muda (pelo painel ou pela TV) e o filtro vai junto.
        val r = post("noite", JSONObject().put("inicio", minutes(23, 30)).put("fim", minutes(7)))
        assertEquals(minutes(23, 30), FiltroNoturno.inicio(ctx))
        assertEquals(minutes(7), FiltroNoturno.fim(ctx))
        assertEquals(minutes(23, 30), r.second.getJSONObject("filtro").getInt("inicio"))
        assertEquals(minutes(23, 30), r.second.getJSONObject("noite").getInt("inicio"))
    }

    @Test fun ownFilterTimeStaysAndGoesBackToFollowing() {
        post("noite", JSONObject().put("inicio", minutes(22)).put("fim", minutes(6)))
        post("filtro", JSONObject().put("inicio", minutes(21)).put("fim", minutes(6)).put("forca", 35))
        assertEquals(minutes(21), Extras.prefs(ctx).getInt(FiltroNoturno.CHAVE_INICIO, -1))
        post("noite", JSONObject().put("inicio", minutes(23)))
        assertEquals("horário próprio do filtro fica", minutes(21), FiltroNoturno.inicio(ctx))
        // Voltar ao mesmo horário da noite apaga o ajuste próprio, como na TV.
        post("filtro", JSONObject().put("inicio", minutes(23)))
        assertFalse(Extras.prefs(ctx).contains(FiltroNoturno.CHAVE_INICIO))
        post("noite", JSONObject().put("inicio", minutes(0)))
        assertEquals(NoiteCasa.inicio(ctx), FiltroNoturno.inicio(ctx))
    }

    private fun folder(): File = listOf("src/main/assets/painel", "app/src/main/assets/painel").map(::File).first { it.isDirectory }

    @Test fun thePanelShowsAndSavesTheHouseNight() {
        val html = File(folder(), "index.html").readText()
        val energia = html.substringAfter("<section id=\"abaEnergia\"").substringBefore("</section>")
        for (id in listOf("cartaoNoiteCasa", "noiteInicio", "noiteFim", "btnNoiteCasa", "statusNoiteCasa"))
            assertTrue("Tela e energia sem id=\"$id\" (cartão Noite da casa)", "id=\"$id\"" in energia)
        val extras = File(folder(), "extras.js").readText()
        assertTrue("extras.js não grava a noite da casa", "chamar('POST', '/api/extras/noite'" in extras)
        val carregar = extras.substringAfter("async function carregarChavesExtras(").substringBefore("\n}")
        assertTrue("carregarChavesExtras não mostra a noite da casa", "e.noite.inicio" in carregar && "e.noite.fim" in carregar)
    }
}
