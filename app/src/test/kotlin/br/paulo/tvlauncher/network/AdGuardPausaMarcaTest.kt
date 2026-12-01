package br.paulo.tvlauncher.network

import br.paulo.tvlauncher.CodeSource
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Revisão do #799: o retomar aceita o DNS automático como obra da rede de segurança quando a marca "caiu_de" aponta o
 * AdGuard. Uma marca de uma queda ANTIGA engolia a troca que a pessoa fez à mão durante a pausa. A pausa e a volta bem
 * sucedida apagam a marca; este teste lê o código e garante as duas chamadas no lugar certo.
 */
class AdGuardPausaMarcaTest {
    private val fonte = CodeSource.file("AdGuardTv.kt").readText()
    private fun corpo(inicio: String): String {
        val i = fonte.indexOf(inicio)
        assertTrue("não achei $inicio", i >= 0)
        return fonte.substring(i, fonte.indexOf("\n    }\n", i))
    }

    @Test fun pausarApagaAMarcaDepoisDeTrocarODns() {
        val pausar = corpo("fun pausar(")
        val trocou = pausar.indexOf("Dns.aplicar(ctx, antes.modo, antes.host)")
        val apagou = pausar.indexOf("Dns.esquecerQueCaiu(ctx)")
        assertTrue(trocou >= 0 && apagou > trocou)
    }

    @Test fun voltaBemSucedidaApagaAMarca() {
        val retomar = corpo("fun retomar(")
        val apagou = retomar.indexOf("Dns.esquecerQueCaiu(ctx)")
        assertTrue(apagou >= 0 && apagou < retomar.indexOf("\"bloqueio de volta\""))
    }
}
