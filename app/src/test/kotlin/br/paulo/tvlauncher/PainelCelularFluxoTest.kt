package br.paulo.tvlauncher

import android.content.Context
import br.paulo.tvlauncher.alarm.Lembretes
import br.paulo.tvlauncher.family.Mural
import br.paulo.tvlauncher.panel.PainelIdeias
import br.paulo.tvlauncher.panel.WebPush
import br.paulo.tvlauncher.settings.Extras
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec

/**
 * O que o celular faz pelo painel (checklist 255/555 Mural, 273/569 Lembretes e Meu time, 323 Avisos no celular): o
 * pedido entra pela rota de verdade (PainelIdeias.rotear, a mesma do POST do painel) e o resultado se confere do lado
 * da TV. NÃO verificado aqui: a tela do painel no navegador do celular e o envio de um push de verdade (precisa de um
 * aparelho inscrito num serviço de push); a inscrição usa uma chave P-256 gerada no teste.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class PainelCelularFluxoTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()

    @Before fun prepara() {
        Extras.definir(ctx, Extras.Chave.MURAL, true)
        Extras.definirTexto(ctx, Mural.CHAVE, "")
        ctx.getSharedPreferences("modo_visita", Context.MODE_PRIVATE).edit().clear().commit()
        ctx.getSharedPreferences("avisos_celular", Context.MODE_PRIVATE).edit().clear().commit()
        Extras.definirTexto(ctx, "lembrete_palavras", "")
    }

    @After fun limpa() {
        Extras.definir(ctx, Extras.Chave.MURAL, false)
        Extras.definirTexto(ctx, Mural.CHAVE, "")
        ctx.getSharedPreferences("modo_visita", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun post(rota: String, corpo: JSONObject) = PainelIdeias.rotear(ctx, "POST", "ideias/$rota", corpo, "192.168.0.9")!!
    private fun mural(acao: String, lista: String, texto: String = "") =
        post("mural", JSONObject().put("acao", acao).put("lista", lista).put("texto", texto))

    // ---- Mural (255 / 555)

    @Test fun recadoDoCelularApareceNaTvEFicaAteLer() {
        val (c, r) = mural("adicionar", "recados", "Ana: Dentista quinta")
        assertEquals(200, c); assertTrue(r.getBoolean("ok"))
        assertEquals(listOf("Ana: Dentista quinta"), Mural.visiveis(ctx).naoLidos)
        mural("lido", "recados", "Ana: Dentista quinta")
        assertTrue("lido sai do que a TV mostra", Mural.visiveis(ctx).naoLidos.isEmpty())
        assertEquals("mas continua na lista", 1, Mural.ler(ctx).recados.size)
        mural("nao_lido", "recados", "Ana: Dentista quinta")
        assertEquals(1, Mural.visiveis(ctx).naoLidos.size)
        mural("remover", "recados", "Ana: Dentista quinta")
        assertTrue(Mural.ler(ctx).recados.isEmpty())
    }

    @Test fun soTresRecadosEComprasSemRepetir() {
        for (i in 1..5) mural("adicionar", "recados", "Recado $i")
        assertEquals(listOf("Recado 3", "Recado 4", "Recado 5"), Mural.ler(ctx).recados)
        mural("adicionar", "compras", "Leite"); mural("adicionar", "compras", "leite ")
        assertEquals(listOf("Leite"), Mural.ler(ctx).compras)
        mural("limpar", "compras")
        assertTrue(Mural.ler(ctx).compras.isEmpty())
    }

    @Test fun pedidoRuimDa400() {
        assertEquals(400, mural("adicionar", "outra", "x").first)
        assertEquals(400, mural("apagar_tudo", "recados", "x").first)
        assertEquals(400, PainelIdeias.rotear(ctx, "POST", "ideias/mural", null, "192.168.0.9")!!.first)
    }

    @Test fun muralDesligadoOuVisitaEscondemDaTv() {
        mural("adicionar", "recados", "Bia: jantar 20h")
        assertEquals(1, Mural.visiveis(ctx).naoLidos.size)
        ctx.getSharedPreferences("modo_visita", Context.MODE_PRIVATE).edit().putBoolean("ativo", true).commit()
        assertTrue("em visita o recado fica escondido", Mural.visiveis(ctx).recados.isEmpty())
        ctx.getSharedPreferences("modo_visita", Context.MODE_PRIVATE).edit().putBoolean("ativo", false).commit()
        Extras.definir(ctx, Extras.Chave.MURAL, false)
        assertTrue("mural desligado", Mural.visiveis(ctx).recados.isEmpty())
        assertEquals("o que foi escrito não se perde", 1, Mural.ler(ctx).recados.size)
    }

    @Test fun recadoComMaisDe60LetrasEncurta() {
        mural("adicionar", "recados", "x".repeat(200))
        assertEquals(Mural.MAX_TEXTO, Mural.ler(ctx).recados.single().length)
    }

    // ---- Lembretes e Meu time (273 / 569)

    @Test fun palavrasDoMeuTimeSaemLimpasEvoltamNoJson() {
        val (c, r) = post("palavras", JSONObject().put("texto", "Palmeiras;  Santos , palmeiras, ab"))
        assertEquals(200, c)
        assertEquals("sem repetir, sem palavra curta", "Palmeiras, Santos", r.getString("palavras"))
    }

    @Test fun lembreteMarcadoApareceNoPainelEApagaPelaChave() {
        val inicio = System.currentTimeMillis() + 3_600_000L
        LembretesTv.editar(ctx) { it + Lembretes.Lembrete("globo", "Globo", "Jogo do time", inicio, inicio + 7_200_000L) }
        val lista = LembretesTv.json(ctx).getJSONArray("lembretes")
        assertEquals(1, lista.length())
        val chave = lista.getJSONObject(0).getString("chave")
        assertEquals("Jogo do time", lista.getJSONObject(0).getString("titulo"))
        assertEquals(404, post("lembretes/apagar", JSONObject().put("chave", "nao|existe")).first)
        assertEquals(200, post("lembretes/apagar", JSONObject().put("chave", chave)).first)
        assertEquals(0, LembretesTv.json(ctx).getJSONArray("lembretes").length())
        assertEquals("apagar de novo = não existe", 404, post("lembretes/apagar", JSONObject().put("chave", chave)).first)
    }

    @Test fun lembreteQueJaPassouNaoSobraNoPainel() {
        val passado = System.currentTimeMillis() - 5 * 3_600_000L
        LembretesTv.editar(ctx) { it + Lembretes.Lembrete("globo", "Globo", "Jogo velho", passado, passado + 3_600_000L) }
        assertEquals(0, LembretesTv.json(ctx).getJSONArray("lembretes").length())
    }

    // ---- Avisos no celular (323): só a lógica da inscrição; sem aparelho real não há push de verdade

    private fun inscricao(endpoint: String): JSONObject {
        val kp = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        return JSONObject().put("endpoint", endpoint).put("keys", JSONObject()
            .put("p256dh", WebPush.b64url(WebPush.cru(kp.public))).put("auth", WebPush.b64url(ByteArray(16) { it.toByte() })))
    }

    private fun inscrever(o: JSONObject, nome: String = "Celular da Ana") =
        post("avisos/inscrever", JSONObject().put("inscricao", o).put("nome", nome))

    @Test fun inscreveCelularDeServicoConhecidoELista() {
        val (c, r) = inscrever(inscricao("https://fcm.googleapis.com/fcm/send/abc123"))
        assertEquals(200, c)
        assertEquals(1, r.getJSONArray("aparelhos").length())
        assertEquals("Celular da Ana", r.getJSONArray("aparelhos").getJSONObject(0).getString("nome"))
    }

    @Test fun servicoDesconhecidoEChavesRuinsSaoRecusados() {
        assertEquals(400, inscrever(inscricao("https://evil.example.com/push/1")).first)
        assertEquals("http puro não vale", 400, inscrever(inscricao("http://fcm.googleapis.com/x")).first)
        val semChaves = JSONObject().put("endpoint", "https://fcm.googleapis.com/x")
        assertEquals(400, inscrever(semChaves).first)
        val chaveRuim = inscricao("https://fcm.googleapis.com/y"); chaveRuim.getJSONObject("keys").put("p256dh", "AAAA")
        assertEquals(400, inscrever(chaveRuim).first)
        assertEquals(400, PainelIdeias.rotear(ctx, "POST", "ideias/avisos/inscrever", JSONObject(), "192.168.0.9")!!.first)
        assertTrue("nada foi gravado", Avisos.inscricoes(ctx).isEmpty())
    }

    @Test fun mesmoEnderecoAtualizaEHaTetoDeAparelhos() {
        inscrever(inscricao("https://fcm.googleapis.com/fcm/send/um"), "Antigo")
        inscrever(inscricao("https://fcm.googleapis.com/fcm/send/um"), "Novo")
        assertEquals(listOf("Novo"), Avisos.inscricoes(ctx).map { it.nome })
        for (i in 2..Avisos.MAX_INSCRICOES) assertEquals(200, inscrever(inscricao("https://fcm.googleapis.com/fcm/send/n$i")).first)
        assertEquals(Avisos.MAX_INSCRICOES, Avisos.inscricoes(ctx).size)
        assertEquals("o 9º é recusado", 400, inscrever(inscricao("https://fcm.googleapis.com/fcm/send/extra")).first)
        assertTrue(Avisos.remover(ctx, "https://fcm.googleapis.com/fcm/send/um"))
        assertFalse("remover de novo: não existe", Avisos.remover(ctx, "https://fcm.googleapis.com/fcm/send/um"))
    }

    @Test fun tiposTemPadraoELigaDesliga() {
        assertTrue(Avisos.ligado(ctx, Avisos.Tipo.LEMBRETE))
        assertFalse(Avisos.ligado(ctx, Avisos.Tipo.CHUVA))
        Avisos.definir(ctx, Avisos.Tipo.CHUVA, true)
        assertTrue(Avisos.ligado(ctx, Avisos.Tipo.CHUVA))
        assertFalse("sem celular inscrito não avisa", Avisos.podeAvisar(ctx, Avisos.Tipo.CHUVA))
        inscrever(inscricao("https://fcm.googleapis.com/fcm/send/z"))
        assertTrue(Avisos.podeAvisar(ctx, Avisos.Tipo.CHUVA))
        Avisos.definir(ctx, Avisos.Tipo.CHUVA, false)
        assertFalse(Avisos.podeAvisar(ctx, Avisos.Tipo.CHUVA))
        assertNotNull(Avisos.json(ctx).getJSONArray("tipos"))
    }
}
