package br.paulo.onetv.celular

import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TransmitirRegrasTest {
    @Test fun aparelhosSemIdOuNomeSaemEOrdemEAlfabetica() {
        val r = JSONObject("""{"aparelhos":[
            {"id":"b","nome":"Quarto","modelo":"Chromecast"},
            {"id":"a","nome":"cozinha","modelo":null},
            {"id":"","nome":"Sem id"},
            {"id":"c","nome":"  "}]}""")
        val l = TransmitirRegras.aparelhos(r)
        assertEquals(listOf("cozinha", "Quarto"), l.map { it.nome })
        assertNull(l[0].modelo); assertEquals("Chromecast", l[1].modelo)
        assertTrue(TransmitirRegras.aparelhos(null).isEmpty() && TransmitirRegras.aparelhos(JSONObject("{}")).isEmpty())
    }

    @Test fun idVaiCodificadoNoCaminho() {
        assertEquals("/api/cast/enviar?de=agora&aparelho=abc-1", TransmitirRegras.caminhoEnviar("abc-1"))
        val c = TransmitirRegras.caminhoEnviar("x&de=foto y")
        assertFalse(c, c.contains("&de=foto") || c.contains(' '))
    }

    @Test fun codigosDoEnvio() {
        assertEquals(TransmitirRegras.Envio.OK, TransmitirRegras.envio(200))
        assertEquals(TransmitirRegras.Envio.NADA_TOCANDO, TransmitirRegras.envio(409))
        assertEquals(TransmitirRegras.Envio.PROCURE_DE_NOVO, TransmitirRegras.envio(400))
        assertEquals(TransmitirRegras.Envio.ENTRAR, TransmitirRegras.envio(401))
        assertEquals(TransmitirRegras.Envio.SEM_TV, TransmitirRegras.envio(0))
        assertEquals(TransmitirRegras.Envio.SEM_TV, TransmitirRegras.envio(ApiTv.DEMOROU))
        assertEquals(TransmitirRegras.Envio.RECUSOU, TransmitirRegras.envio(500))
    }

    @Test fun estadoDesconhecidoNuncaViraParada() {
        val d = TransmitirRegras.estado(JSONObject("""{"transmitindo":null,"destino":null,"situacao":"desconhecido"}"""))
        assertEquals(TransmitirRegras.Situacao.DESCONHECIDA, d.situacao)
        assertEquals(TransmitirRegras.Situacao.DESCONHECIDA, TransmitirRegras.estado(null).situacao)
        assertFalse(TransmitirRegras.definitivo(d.situacao))
    }

    @Test fun estadoLidoDaTv() {
        fun e(s: String) = TransmitirRegras.estado(JSONObject(s))
        assertEquals(TransmitirRegras.Situacao.TOCANDO, e("""{"transmitindo":true,"destino":"Quarto","situacao":"tocando"}""").situacao)
        assertEquals("Quarto", e("""{"transmitindo":true,"destino":"Quarto","situacao":"tocando"}""").destino)
        assertEquals(TransmitirRegras.Situacao.ENVIANDO, e("""{"transmitindo":false,"destino":null,"situacao":"enviando"}""").situacao)
        assertEquals(TransmitirRegras.Situacao.FALHOU, e("""{"transmitindo":false,"situacao":"falhou"}""").situacao)
        assertEquals(TransmitirRegras.Situacao.SEM_REDE, e("""{"transmitindo":false,"situacao":"sem_rede"}""").situacao)
        assertEquals(TransmitirRegras.Situacao.NAO_TOCOU, e("""{"transmitindo":false,"situacao":"nao_tocou"}""").situacao)
        assertEquals(TransmitirRegras.Situacao.PERDEU, e("""{"transmitindo":false,"situacao":"perdeu"}""").situacao)
        assertTrue(TransmitirRegras.definitivo(TransmitirRegras.Situacao.PERDEU))
        assertEquals(TransmitirRegras.Situacao.IDENTIDADE, e("""{"situacao":"identidade"}""").situacao)
        assertEquals(TransmitirRegras.Situacao.PARADA, e("""{"transmitindo":false,"destino":null,"situacao":""}""").situacao)
        assertEquals(TransmitirRegras.Situacao.TOCANDO, e("""{"transmitindo":true,"situacao":""}""").situacao)
        assertTrue(TransmitirRegras.definitivo(TransmitirRegras.Situacao.TOCANDO))
    }

    @Test fun cadaTextoNovoTemTraducaoEmTodasAsLinguasDoApp() {
        val chaves = listOf("cel_cast_botao", "cel_cast_titulo", "cel_cast_procurando", "cel_cast_nenhuma", "cel_cast_so_em_casa",
            "cel_cast_nada", "cel_cast_enviando", "cel_cast_tocando", "cel_cast_falhou", "cel_cast_sem_rede", "cel_cast_nao_tocou", "cel_cast_perdeu", "cel_cast_identidade", "cel_cast_acabou",
            "cel_cast_parar", "cel_cast_parada", "cel_cast_sem_sinal", "cel_cast_de_novo")
        val res = listOf(File("src/main/res"), File("celular/src/main/res")).first { it.isDirectory }
        val pastas = res.listFiles { f -> f.isDirectory && f.name.startsWith("values") && File(f, "strings.xml").isFile }!!
        assertTrue(pastas.size >= 15)
        for (p in pastas) { val t = File(p, "strings.xml").readText(); for (c in chaves) assertTrue("${p.name} sem $c", "name=\"$c\"" in t) }
    }

    @Test fun semConfirmacaoSoDepoisDeEnviarEComEstadoDesconhecido() {
        assertTrue(TransmitirRegras.semConfirmacao(TransmitirRegras.Situacao.DESCONHECIDA, true))
        assertFalse(TransmitirRegras.semConfirmacao(TransmitirRegras.Situacao.DESCONHECIDA, false))
        assertFalse(TransmitirRegras.semConfirmacao(TransmitirRegras.Situacao.PARADA, true))
        assertFalse(TransmitirRegras.semConfirmacao(TransmitirRegras.Situacao.ENVIANDO, true))
    }
}
