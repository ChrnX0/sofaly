package br.paulo.tvlauncher

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Volta à HOME sem esperar o sistema (atrace da Sala, v493072, 09/12/2026): cada volta fazia ~17 ms de chamadas
 * síncronas (requestNetwork, getAllNetworks, sessões de mídia, contas, dono, getMemoryInfo, getVolumeList) na thread
 * da tela. Guarda cada uma no fundo ou em cache.
 */
class HomeVoltaLeveTest {
    private fun corpo(arq: String, inicio: String): String {
        val t = CodeSource.file(arq).readText()
        assertTrue("sumiu de $arq: $inicio", inicio in t)
        return t.substringAfter(inicio).substringBefore("\n}")
    }

    @Test fun redeNaFilaDoFundo() {
        val vigiar = corpo("HomeOffline.kt", "fun MainActivity.vigiarRedeParaClima(")
        assertTrue("registro da rede voltou para a thread da tela",
            vigiar.substringAfter("semRede.fila.rodar").contains("registerDefaultNetworkCallback"))
        assertFalse(vigiar.substringBefore("semRede.fila.rodar").contains("registerDefaultNetworkCallback"))
        val avaliar = corpo("HomeOffline.kt", "fun MainActivity.avaliarSemInternet(")
        assertTrue("estado da internet lido fora da fila", avaliar.substringAfter("semRede.fila.rodar").contains("estadoInternet("))
        assertFalse(avaliar.substringBefore("semRede.fila.rodar").contains("estadoInternet("))
        assertTrue("resposta velha pode pintar a pílula", avaliar.contains("vez == semRede.vez"))
        val parar = corpo("HomeOffline.kt", "fun MainActivity.pararVigiaRede(")
        assertTrue(parar.substringAfter("semRede.fila.rodar").contains("unregisterNetworkCallback"))
    }

    @Test fun sessoesDeMidiaNoFundo() {
        val t = CodeSource.file("TocandoAgoraTv.kt").readText()
        val ligar = t.substringAfter("fun ligar(").substringBefore("\n        fun ")
        assertTrue("getActiveSessions voltou para a thread da tela", ligar.substringAfter("fila.rodar").contains("getActiveSessions"))
        assertFalse(ligar.substringBefore("fila.rodar").contains("getActiveSessions"))
        assertTrue("o receiver voltou a ser registrado a cada volta", ligar.substringBefore("ctx.registerReceiver").contains("if (!nossoLigado)"))
    }

    @Test fun contasSoDepoisDasRegrasBaratas() {
        val c = corpo("HomeAmbient.kt", "fun MainActivity.talvezPerguntarQuemVe(")
        assertTrue(c.indexOf("val semContar") in 0 until c.indexOf("Perfil.perfis("))
        assertTrue("contas lidas mesmo sem poder perguntar", c.contains("if (semContar) Perfil.perfis(this)"))
    }

    @Test fun recongelarOlhaAListaAntesDoDono() {
        val c = corpo("HomeAppFreeze.kt", "fun MainActivity.recongelarPendentes(")
        assertTrue("pergunta ao sistema se é dono antes de ver se há o que congelar",
            c.indexOf("if (pendentes.isEmpty()) return") in 0 until c.indexOf("podeCongelar()"))
    }

    @Test fun aparelhoEPendrivesGuardados() {
        val mov = CodeSource.file("MovimentoAdaptativo.kt").readText()
        assertTrue("getMemoryInfo a cada volta", mov.substringAfter("fun doAparelho(").startsWith("ctx: Context): Nivel = nivelDoAparelho ?:"))
        val pd = corpo("HomeCrossItems.kt", "internal fun MainActivity.pendrivesCruz(")
        assertTrue("pendrives sem cache", pd.contains("c.lista ?: lerPendrives(this)"))
        assertTrue("releitura saiu do fundo", pd.substringAfter("Fundo.rodar").contains("lerPendrives(app)"))
    }
}
