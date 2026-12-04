package br.paulo.tvlauncher

import android.content.Context
import br.paulo.tvlauncher.network.Cenas
import br.paulo.tvlauncher.panel.PainelExtras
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
 * Cenas pelo celular (checklist 567): as rotas do painel que o celular usa para listar, criar, testar e apagar cenas, e o
 * link /cena/<token>. Só o catálogo fechado de ações entra; criar e apagar pedem o PIN do painel. NÃO verificado: rodar
 * uma cena de verdade na TV (luz, app) e a tela do painel no celular; "testar" só foi exercitado com ação recusada, para
 * não pedir confirmação numa TV.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class PainelCenasFluxoTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    private val luz = """{"acoes":[{"tipo":"casa","entidade":"light.sala_teto","acao":"desligar"}]}"""

    @Before fun prepara() { Cenas.lista(ctx).forEach { Cenas.apagar(ctx, it.nome) } }
    @After fun limpa() { Cenas.lista(ctx).forEach { Cenas.apagar(ctx, it.nome) } }

    private fun rota(metodo: String, r: String, corpo: JSONObject?, elevada: Boolean = true) =
        PainelExtras.rotear(ctx, metodo, r, corpo, emptyMap(), elevada, "192.168.0.9")!!

    private fun criar(nome: String, acoes: String = luz, elevada: Boolean = true) =
        rota("POST", "cenas/criar", JSONObject().put("nome", nome).put("acoes", JSONObject(acoes)), elevada)

    @Test fun criarPedeOPinESoGuardaDepoisDele() {
        val (c, r) = criar("Cinema", elevada = false)
        assertEquals(403, c); assertTrue(r.getBoolean("precisaPin"))
        assertTrue("sem PIN nada foi criado", Cenas.lista(ctx).isEmpty())
    }

    @Test fun criaListaEDevolveOTokenUmaVezSo() {
        val (c, r) = criar("Cinema")
        assertEquals(200, c)
        val token = r.getString("token")
        assertTrue(Regex("^[0-9a-f]{32}$").matches(token))
        val lista = rota("GET", "cenas", null, elevada = false).second.getJSONArray("cenas")
        assertEquals(1, lista.length()); assertEquals("Cinema", lista.getJSONObject(0).getString("nome"))
        assertFalse("o token não volta na lista", lista.toString().contains(token))
        assertFalse("nem fica guardado em claro", ctx.getSharedPreferences("cenas", Context.MODE_PRIVATE).all.values.joinToString().contains(token))
    }

    @Test fun acaoForaDoCatalogoEhRecusadaComMotivo() {
        for (a in listOf(
            """{"acoes":[{"tipo":"shell","cmd":"rm -rf /"}]}""",
            """{"acoes":[{"tipo":"casa","entidade":"lock.porta","acao":"desligar"}]}""",
            """{"acoes":[]}""")) {
            val (c, r) = criar("Ruim", a)
            assertEquals(a, 400, c); assertTrue(r.getString("erro").isNotEmpty())
        }
        assertTrue(Cenas.lista(ctx).isEmpty())
    }

    @Test fun nomeInvalidoCenaDentroDeCenaELimiteSaoRecusados() {
        assertEquals(400, criar("../etc").first)
        assertEquals(400, criar("").first)
        assertEquals("cena dentro de cena", 400, criar("Laco", """{"acoes":[{"tipo":"rodar_cena","cena":"Cinema"}]}""").first)
        for (i in 1..Cenas.MAX_CENAS) assertEquals(200, criar("Cena $i").first)
        assertEquals("a 21ª passa do limite", 400, criar("Cena 21").first)
        assertEquals("mas substituir pelo nome ainda pode", 200, criar("Cena 3").first)
        assertEquals(Cenas.MAX_CENAS, Cenas.lista(ctx).size)
    }

    @Test fun testarSoRecusaForaDoCatalogoSemRodarNada() {
        val (c, r) = rota("POST", "cenas/testar", JSONObject().put("acoes", JSONObject("""{"acoes":[{"tipo":"shell","cmd":"reboot"}]}""")), elevada = false)
        assertEquals(200, c)
        assertTrue(r.getJSONArray("recusadas").length() > 0)
        assertFalse("nada foi proposto à TV", r.has("id"))
        assertEquals(400, rota("POST", "cenas/testar", JSONObject(), elevada = false).first)
    }

    @Test fun apagarPedePinEDa404DaSegundaVez() {
        criar("Cinema")
        assertEquals(403, rota("POST", "cenas/apagar", JSONObject().put("nome", "Cinema"), elevada = false).first)
        assertEquals(1, Cenas.lista(ctx).size)
        assertEquals(200, rota("POST", "cenas/apagar", JSONObject().put("nome", "Cinema")).first)
        assertEquals(404, rota("POST", "cenas/apagar", JSONObject().put("nome", "Cinema")).first)
    }

    @Test fun linkDaCenaComTokenErradoOuMetodoErradoNaoRoda() {
        criar("Cinema")
        assertEquals(404, PainelExtras.cena(ctx, "POST", "0".repeat(32), "192.168.0.9").first)
        assertEquals("token mal formado", 404, PainelExtras.cena(ctx, "POST", "../x", "192.168.0.9").first)
        assertEquals(405, PainelExtras.cena(ctx, "GET", "0".repeat(32), "192.168.0.9").first)
    }
}
