package br.paulo.tvlauncher

import android.content.Intent
import br.paulo.tvlauncher.network.BetweenTvs
import br.paulo.tvlauncher.network.EntreTvs
import br.paulo.tvlauncher.player.ContinuarOutraTv
import br.paulo.tvlauncher.player.JuntoRegras
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * "Continuar em outra TV" (checklist 493): parou na sala, continua no quarto. Sem as duas TVs: a "rede" entre elas é um
 * transporte de teste e o pedido que a TV de origem monta é o JSON de verdade, entregue à TV de destino (que confere de
 * volta, guarda o pedido e abre o cartão). Os dois lados rodam um depois do outro no mesmo processo.
 * NÃO cobre: o cartão desenhado (JuntoTelaTest), abrir o vídeo no mesmo ponto no player e duas casas de verdade.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class ContinuarOutraTvFluxoTest {
    private val ctx get() = RuntimeEnvironment.getApplication()
    private class Chamada(val host: String, val caminho: String, val corpo: JSONObject?)
    private val chamadas = java.util.Collections.synchronizedList(ArrayList<Chamada>())
    private var codigoDaConferencia = 200
    private var respostaDoEnvio = 200

    @Before fun prepara() {
        AppContext.app = ctx
        ContinuarOutraTv.esquecer()
        // O limite de pedidos por hora vive no objeto (entre os testes da classe): começa zerado em cada um.
        ContinuarOutraTv::class.java.getDeclaredField("recebidosHora").apply { isAccessible = true }
            .let { (it.get(ContinuarOutraTv) as MutableList<*>).clear() }
        BetweenTvs.save(ctx, true)
        ctx.getSharedPreferences("tunel_seguro", 0).edit().putString("nome", "sofaly-sala.tail1234.ts.net").commit()
        EntreTvs.tvsDeTeste = listOf(JuntoRegras.Tv("sofaly-quarto", true))
        EntreTvs.transporteDeTeste = { host, caminho, corpo ->
            chamadas += Chamada(host, caminho, corpo)
            val conferindo = caminho.endsWith("/estado")
            EntreTvs.Resposta(if (conferindo) codigoDaConferencia else respostaDoEnvio, JSONObject().put("ok", true), 40)
        }
    }

    @After fun limpa() {
        ContinuarOutraTv.esquecer()
        EntreTvs.tvsDeTeste = null; EntreTvs.transporteDeTeste = null
        BetweenTvs.save(ctx, false)
    }

    private fun intentDoPlayer(chave: String, url: String?) = Intent().putExtra("host", "sofaly-quarto").putExtra("titulo", "Férias em família")
        .putExtra("chave", chave).putExtra("pos", 3_723_000L).apply { if (url != null) putExtra("url", url) }

    /** Lado da sala: manda e devolve o corpo exato que saiu pela "rede". O envio roda no fundo: espera até 5 s. */
    private fun enviar(chave: String, url: String?): JSONObject {
        ContinuarOutraTv.doPlayer(ctx, intentDoPlayer(chave, url))
        val fim = System.currentTimeMillis() + 5_000
        while (chamadas.none { it.caminho == "/continuar" } && System.currentTimeMillis() < fim) Thread.sleep(20)
        return JSONObject(chamadas.first { it.caminho == "/continuar" }.corpo!!.toString())
    }

    private fun virarOQuarto() {   // agora somos a TV de destino; quem manda é a "sala"
        EntreTvs.tvsDeTeste = listOf(JuntoRegras.Tv("sofaly-sala", true)); chamadas.clear()
    }

    @Test fun salaMandaTituloChavePosicaoETokenParaOQuarto() {
        val corpo = enviar("arquivo:Ferias.mkv", "smb://nas.local/filmes/Ferias.mkv")
        assertEquals("sofaly-quarto", chamadas.first { it.caminho == "/continuar" }.host)
        assertEquals("Férias em família", corpo.getString("titulo"))
        assertEquals("arquivo:Ferias.mkv", corpo.getString("chave"))
        assertEquals(3_723_000L, corpo.getLong("pos"))
        assertEquals("sofaly-sala", corpo.getString("de"))
        assertTrue(JuntoRegras.tokenValido(corpo.getString("token")))
        assertEquals("smb://nas.local/filmes/Ferias.mkv", corpo.getString("url"))
    }

    @Test fun quartoConfereDeVoltaGuardaOPedidoEAbreOCartao() {
        val corpo = enviar("arquivo:Ferias.mkv", "smb://nas.local/filmes/Ferias.mkv")
        virarOQuarto()
        val (cod, _) = ContinuarOutraTv.receber(ctx, JSONObject(corpo.toString()))
        assertEquals(200, cod)
        assertEquals("/continuar/${corpo.getString("token")}/estado", chamadas.single().caminho)   // conferiu na TV que mandou
        assertEquals("sofaly-sala", chamadas.single().host)
        val p = ContinuarOutraTv.pendente()!!
        assertEquals("Férias em família", p.titulo); assertEquals(3_723_000L, p.posMs); assertEquals("arquivo:Ferias.mkv", p.chave)
        val aberta: Intent? = shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity
        assertNotNull(aberta)
        assertTrue(aberta!!.component!!.className.endsWith("ContinuarActivity"))
        ContinuarOutraTv.esquecer()
        assertNull(ContinuarOutraTv.pendente())   // "Agora não" / "Continuar" limpam
    }

    @Test fun conferenciaDeVoltaEDeUsoUnicoETokenErradoNaoPassa() {
        val corpo = enviar("tmdb:filme:603", null)
        val token = corpo.getString("token")
        assertEquals(404, ContinuarOutraTv.estado("t".repeat(24)).first)   // token que ninguém mandou
        assertEquals(200, ContinuarOutraTv.estado(token).first)
        assertEquals(404, ContinuarOutraTv.estado(token).first)            // já foi usado
    }

    @Test fun pedidoSemConferenciaOuDeTvForaDaContaNaoAbreCartao() {
        val corpo = enviar("tmdb:filme:603", null)
        virarOQuarto()
        codigoDaConferencia = 404   // a TV de lá não conhece o pedido: alguém na internet dizendo ser a sala
        assertEquals(403, ContinuarOutraTv.receber(ctx, JSONObject(corpo.toString())).first)
        assertNull(ContinuarOutraTv.pendente())
        codigoDaConferencia = 200
        EntreTvs.tvsDeTeste = listOf(JuntoRegras.Tv("sofaly-outra", true))   // "de" não é da nossa conta
        assertEquals(403, ContinuarOutraTv.receber(ctx, JSONObject(corpo.toString())).first)
        assertNull(ContinuarOutraTv.pendente())
    }

    @Test fun desligadoOuSemTokenOuChaveInventadaNaoPassa() {
        val corpo = enviar("tmdb:filme:603", null)
        virarOQuarto()
        BetweenTvs.save(ctx, false)
        assertEquals(403, ContinuarOutraTv.receber(ctx, JSONObject(corpo.toString())).first)   // "TVs da família" desligado
        BetweenTvs.save(ctx, true)
        assertEquals(400, ContinuarOutraTv.receber(ctx, JSONObject(corpo.toString()).put("token", "")).first)
        assertEquals(400, ContinuarOutraTv.receber(ctx, JSONObject(corpo.toString()).put("chave", "qualquer-coisa")).first)
        assertEquals(400, ContinuarOutraTv.receber(ctx, JSONObject(corpo.toString()).put("pos", -1)).first)
        assertEquals(400, ContinuarOutraTv.receber(ctx, null).first)
        assertNull(ContinuarOutraTv.pendente())
    }

    @Test fun enderecoDaInternetNaoViajaNoPedido() {
        val corpo = enviar("arquivo:x.mkv", "http://exemplo.com/x.mkv")   // http fora da casa
        virarOQuarto()
        assertEquals(200, ContinuarOutraTv.receber(ctx, JSONObject(corpo.toString())).first)
        assertNull(ContinuarOutraTv.pendente()!!.url)
    }

    @Test fun deOutraCasaPeloRelayNaoConferePorHttpEDescartaOEndereco() {
        val corpo = JSONObject().put("titulo", "Duna").put("chave", "tmdb:filme:693134").put("pos", 2_000_000L)
            .put("url", "smb://nas.local/Duna.mkv").put("de", "x").put("token", br.paulo.tvlauncher.network.Cenas.gerarToken())
        EntreTvs.tvsDeTeste = emptyList(); chamadas.clear()   // nenhuma TV da conta: só vale o envelope do relay
        val (cod, _) = ContinuarOutraTv.receber(ctx, corpo, deRelay = "relay:casa123")
        assertEquals(200, cod)
        assertTrue(chamadas.isEmpty())   // não chamou ninguém de volta
        val p = ContinuarOutraTv.pendente()!!
        assertEquals("relay:casa123", p.de); assertNull(p.url)
    }

    @Test fun onzeDeDentroDeUmaHoraEstouraOLimite() {
        val corpo = enviar("tmdb:filme:603", null)
        virarOQuarto()
        val ultimos = (1..11).map { ContinuarOutraTv.receber(ctx, JSONObject(corpo.toString())).first }
        assertEquals(429, ultimos.last())
    }

    @Test fun falhaNaRedeNoEnvioMantemOTokenUsavelUmaVezSo() {
        respostaDoEnvio = 0
        val corpo = enviar("tmdb:filme:603", null)   // o envio falha (TV do quarto desligada), mas o token já foi guardado 5 min
        assertEquals(200, ContinuarOutraTv.estado(corpo.getString("token")).first)
        assertEquals(404, ContinuarOutraTv.estado(corpo.getString("token")).first)
    }
}
