package br.paulo.tvlauncher

import br.paulo.tvlauncher.network.BetweenTvs
import br.paulo.tvlauncher.network.EntreTvs
import br.paulo.tvlauncher.player.JuntoRegras
import br.paulo.tvlauncher.player.SessaoJunto
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

/**
 * Assistir junto (checklist 88, 415, 494), sem as duas TVs: a "rede" entre elas é trocada por um transporte de teste e o
 * convite que o anfitrião manda é o JSON de verdade, entregue ao convidado (que confere de volta, aceita e recebe os
 * eventos). Um processo só tem uma sessão, então os dois lados rodam um depois do outro, com o mesmo JSON no meio.
 * O player (VodActivity) e o tempo real de duas casas não entram: não verifiquei.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class SessaoJuntoFluxoTest {
    private val ctx get() = RuntimeEnvironment.getApplication()
    private val chave = "tmdb:filme:603"
    private class Chamada(val host: String, val caminho: String, val corpo: JSONObject?)
    private val chamadas = ArrayList<Chamada>()
    private var respostaCodigo = 200

    @Before fun prepara() {
        AppContext.app = ctx
        // O limite de 10 convites por hora é do objeto (vive entre os testes da classe): começa zerado em cada um.
        SessaoJunto::class.java.getDeclaredField("convitesHora").apply { isAccessible = true }.let { (it.get(SessaoJunto) as MutableList<*>).clear() }
        BetweenTvs.save(ctx, true)
        ctx.getSharedPreferences("tunel_seguro", 0).edit().putString("nome", "sofaly-sala.tail1234.ts.net").commit()
        EntreTvs.tvsDeTeste = listOf(JuntoRegras.Tv("sofaly-quarto", true))
        EntreTvs.transporteDeTeste = { host, caminho, corpo ->
            chamadas += Chamada(host, caminho, corpo)
            EntreTvs.Resposta(respostaCodigo, JSONObject().put("ok", true), 40)
        }
    }

    @After fun limpa() {
        SessaoJunto.encerrar(ctx, avisarOutra = false); SessaoJunto.recusar()
        EntreTvs.tvsDeTeste = null; EntreTvs.transporteDeTeste = null
        BetweenTvs.save(ctx, false)
    }

    private fun convidar(): JSONObject {
        assertNull(SessaoJunto.convidar(ctx, "sofaly-quarto", "Matrix", chave))
        val c = chamadas.single { it.caminho == "/junto/convite" }
        return c.corpo!!
    }

    @Test fun anfitriaoMandaOConviteComTokenEFicaComASessao() {
        val corpo = convidar()
        assertTrue(SessaoJunto.atual!!.anfitriao)
        assertEquals("sofaly-sala", corpo.getString("de"))
        assertEquals("Matrix", corpo.getString("titulo")); assertEquals(chave, corpo.getString("chave"))
        assertTrue(JuntoRegras.tokenValido(corpo.getString("token")))
        assertEquals("sofaly-quarto", chamadas.single().host)
    }

    @Test fun anfitriaoNaoConvidaTvForaDaListaNemChaveInvalida() {
        assertEquals("tv", SessaoJunto.convidar(ctx, "sofaly-estranha", "Matrix", chave))
        assertEquals("titulo", SessaoJunto.convidar(ctx, "sofaly-quarto", "Matrix", "qualquer-coisa"))
        assertTrue(chamadas.isEmpty()); assertNull(SessaoJunto.atual)
    }

    @Test fun semRedeOuRecusadoDesfazAsessao() {
        respostaCodigo = 0
        assertEquals("rede", SessaoJunto.convidar(ctx, "sofaly-quarto", "Matrix", chave)); assertNull(SessaoJunto.atual)
        respostaCodigo = 403
        assertEquals("recusado", SessaoJunto.convidar(ctx, "sofaly-quarto", "Matrix", chave)); assertNull(SessaoJunto.atual)
    }

    @Test fun convidadoConfereDeVoltaAceitaERecebeOsEventos() {
        val convite = convidar()
        SessaoJunto.encerrar(ctx, avisarOutra = false)   // agora somos a outra TV (o quarto)
        EntreTvs.tvsDeTeste = listOf(JuntoRegras.Tv("sofaly-sala", true)); chamadas.clear()
        val (cod, _) = SessaoJunto.receberConvite(ctx, JSONObject(convite.toString()))
        assertEquals(200, cod)
        assertEquals("/junto/${convite.getString("token")}/estado", chamadas.single().caminho)   // conferiu de volta na TV que convidou
        assertEquals("Matrix", SessaoJunto.convitePendente()!!.titulo)
        SessaoJunto.aceitar(ctx)
        val s = SessaoJunto.atual!!
        assertFalse(s.anfitriao); assertTrue(s.aceita); assertEquals(chave, s.chave)

        val token = convite.getString("token")
        fun evento(seq: Long, tocando: Boolean, pos: Long, reacao: String = "") =
            JSONObject().put("seq", seq).put("tocando", tocando).put("pos", pos).put("atraso", 20).put("chave", chave).put("reacao", reacao).put("sair", false)
        assertEquals(200, SessaoJunto.receberEvento(ctx, token, "evento", evento(1, true, 61_000)).first)
        assertEquals(1, s.seqRecebido)
        assertEquals(200, SessaoJunto.receberEvento(ctx, token, "evento", evento(3, false, 90_000)).first)   // pausou lá
        assertEquals(3, s.seqRecebido)
        assertEquals(200, SessaoJunto.receberEvento(ctx, token, "evento", evento(2, true, 1_000)).first)    // atrasado: ignora
        assertEquals(3, s.seqRecebido)
        // A sincronia: o evento de pausa leva a posição; daqui o player pula só se passar do limiar.
        assertNotNull(JuntoRegras.alvo(localMs = 80_000, remotoMs = 90_000, remotoTocando = false, atrasoMs = 20, chave = chave))
        assertNull(JuntoRegras.alvo(localMs = 89_800, remotoMs = 90_000, remotoTocando = false, atrasoMs = 20, chave = chave))
    }

    @Test fun conviteDeTvForaDaContaOuSemConferenciaNaoPassa() {
        val convite = convidar(); SessaoJunto.encerrar(ctx, avisarOutra = false)
        EntreTvs.tvsDeTeste = listOf(JuntoRegras.Tv("sofaly-outra", true))   // quem convidou não é da nossa conta
        assertEquals(403, SessaoJunto.receberConvite(ctx, JSONObject(convite.toString())).first)
        EntreTvs.tvsDeTeste = listOf(JuntoRegras.Tv("sofaly-sala", true)); respostaCodigo = 404   // a TV de lá não conhece o convite
        assertEquals(403, SessaoJunto.receberConvite(ctx, JSONObject(convite.toString())).first)
        assertNull(SessaoJunto.convitePendente())
    }

    @Test fun desligadoNaoRecebeConviteENaoPassaDe10PorHora() {
        BetweenTvs.save(ctx, false)
        assertEquals(403, SessaoJunto.receberConvite(ctx, JSONObject().put("token", "x")).first)
        BetweenTvs.save(ctx, true)
        val ultimo = (1..11).map { SessaoJunto.receberConvite(ctx, JSONObject().put("token", "x")).first }.last()
        assertEquals(429, ultimo)
    }

    @Test fun eventoComTokenErradoNaoMexeNaSessaoEQuemSaiEncerra() {
        val convite = convidar(); val token = convite.getString("token")
        assertEquals(404, SessaoJunto.receberEvento(ctx, "t".repeat(24), "evento", JSONObject()).first)
        assertEquals(400, SessaoJunto.receberEvento(ctx, token, "evento", JSONObject().put("seq", -5)).first)   // evento inválido
        assertNotNull(SessaoJunto.atual)
        assertEquals(200, SessaoJunto.receberEvento(ctx, token, "sair", null).first)
        assertNull(SessaoJunto.atual)
    }

    @Test fun sairPeloPlayerAvisaAOutraTv() {
        val convite = convidar(); chamadas.clear()
        SessaoJunto.encerrar(ctx, avisarOutra = true)
        assertEquals("/junto/${convite.getString("token")}/sair", chamadas.single().caminho)
        assertNull(SessaoJunto.atual)
    }
}
