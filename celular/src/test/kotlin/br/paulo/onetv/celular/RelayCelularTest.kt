package br.paulo.onetv.celular

import br.paulo.tvlauncher.relay.RelayHouses
import br.paulo.tvlauncher.relay.RelayPairing
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Controle de fora de casa pelo relay (decisão A, 26/11/2026): o que vai pela caixa e quando trocar as chaves. */
class RelayCelularTest {
    @Test fun soTeclaETextoVaoPeloRelay() {
        val t = RelayCelular.mensagem("/api/tela/tecla", JSONObject().put("tecla", "inicio"), 1L)!!
        assertEquals(RelayPairing.Comando.Tecla("inicio"), RelayPairing.comando(t))
        val x = RelayCelular.mensagem("/api/tela/texto", JSONObject().put("texto", "novela"), 1L)!!
        assertEquals(RelayPairing.Comando.Texto("novela"), RelayPairing.comando(x))
        assertNull(RelayCelular.mensagem("/api/arquivos/tocar", JSONObject().put("caminho", "x"), 1L))
        assertNull(RelayCelular.mensagem("/api/tela/tecla", JSONObject(), 1L))
    }

    @Test fun trocaAsChavesSoDepoisDeDarCertoEmCasa() {
        assertTrue(ApiTv.deveParearRelay(200, temRelay = false, caminho = "/api/estado", jaRecusou = false))
        assertFalse(ApiTv.deveParearRelay(0, false, "/api/estado", false))          // fora de casa: não dá
        assertFalse(ApiTv.deveParearRelay(401, false, "/api/estado", false))        // sem sessão do dono
        assertFalse(ApiTv.deveParearRelay(200, true, "/api/estado", false))         // já tem
        assertFalse(ApiTv.deveParearRelay(200, false, "/api/estado", true))         // TV antiga recusou neste processo
        assertFalse(ApiTv.deveParearRelay(200, false, "/api/relay/parear", false))  // não entra em laço
        assertFalse(ApiTv.deveParearRelay(200, false, "/api/aparelho/emitir", false))
    }

    @Test fun apresentaCadaTvAOutra() {
        val a = RelayCelular.TvRelay("a".repeat(20), ByteArray(32) { 1 })
        val b = RelayCelular.TvRelay("b".repeat(20), ByteArray(32) { 2 })
        val (paraA, paraB) = RelayCelular.apresentar(a, "Sala", b, "Casa da Vó", 9L)!!
        val vaiParaA = RelayHouses.lerCasa(paraA)!!
        val vaiParaB = RelayHouses.lerCasa(paraB)!!
        assertEquals(b.id, vaiParaA.id); assertEquals("Casa da Vó", vaiParaA.nome); assertTrue(vaiParaA.xPub.contentEquals(b.x))
        assertEquals(a.id, vaiParaB.id); assertEquals("Sala", vaiParaB.nome)
        assertNull(RelayCelular.apresentar(a, "Sala", a, "Sala", 9L))   // a mesma TV duas vezes
    }

    @Test fun rotulosDoLigarDuasTvsNaoSeRepetem() {
        val casa: (String) -> String = { it.ifEmpty { "Casa" } }
        fun tv(nome: String, ip: String, casa: String = "") = Pareamento.Tv(nome, ip, casa = casa)
        assertEquals(listOf("Sala", "Praia"), RelayCelular.joinLabels(listOf(tv("Sala", "1.1.1.1"), tv("Praia", "2.2.2.2")), casa))
        assertEquals(listOf("9.9.9.9", "Sala"), RelayCelular.joinLabels(listOf(tv("", "9.9.9.9"), tv("Sala", "1.1.1.1")), casa))
        // Mesmo nome em casas diferentes: a casa. Mesmo nome na mesma casa: o IP.
        assertEquals(listOf("Sala (Casa)", "Sala (Praia)", "Quarto"),
            RelayCelular.joinLabels(listOf(tv("Sala", "1.1.1.1"), tv("Sala", "1.1.1.1", "Praia"), tv("Quarto", "3.3.3.3")), casa))
        assertEquals(listOf("Sala (1.1.1.1)", "Sala (1.1.1.2)"),
            RelayCelular.joinLabels(listOf(tv("Sala", "1.1.1.1", "Praia"), tv("Sala", "1.1.1.2", "Praia")), casa))
    }
}
