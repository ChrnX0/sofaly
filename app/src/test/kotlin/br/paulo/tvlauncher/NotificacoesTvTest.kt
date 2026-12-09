package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificacoesTvTest {
    private val agora = 1_000_000_000_000L
    private fun ha(min: Long) = NotificacoesTv.haQuanto(agora - min * 60_000, agora, "ontem", "agora")

    @Test fun faixas() {
        assertEquals("agora", ha(0))
        assertEquals("12 min", ha(12))
        assertEquals("3 h", ha(3 * 60 + 20))
        assertEquals("ontem", ha(30 * 60))
        assertEquals("4 d", ha(4 * 24 * 60))
    }

    @Test fun relogioAdiantadoNaoDaNegativo() = assertEquals("agora", NotificacoesTv.haQuanto(agora + 90_000, agora, "ontem", "agora"))

    /** Abertura a frio (09/12/2026, A/B da G): o ouvinte liga junto com o processo; ler as notificações (40-80 ms na fila
     *  principal) só depois do 1º quadro da HOME. Toda leitura passa pelo AfterFirstFrame. */
    @Test fun ouvinteEsperaO1oQuadroDaHome() {
        val src = CodeSource.file("OuvinteNotificacoes.kt").readText()
        val conectou = src.substringAfter("override fun onListenerConnected()").substringBefore("override fun onListenerDisconnected")
        assertTrue(conectou.contains("AfterFirstFrame.run(ESPERA_HOME_MS)"))
        assertEquals("activeNotifications só dentro do bloco adiado", conectou.indexOf("activeNotifications") > conectou.indexOf("AfterFirstFrame.run"), true)
        val releia = src.substringAfter("private fun releia()").substringBefore("private fun releiaAgora()")
        assertTrue(releia.contains("AfterFirstFrame.run(ESPERA_HOME_MS)"))
        assertEquals("releiaAgora só pelos blocos adiados", 2, Regex("releiaAgora\\(\\)").findAll(src.substringBefore("private fun releiaAgora()")).count())
    }
}
