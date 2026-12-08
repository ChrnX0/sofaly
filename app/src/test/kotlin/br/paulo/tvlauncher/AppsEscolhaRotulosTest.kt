package br.paulo.tvlauncher

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Cada modo da AppsEscolhaActivity diz o seu estado na linha do app (Revisão 04/12/2026, item 174): o modo hóspede caía
 * no ramo de esconder apps e mostrava "Netflix: escondido" numa lista de apps limpos na saída.
 */
class AppsEscolhaRotulosTest {
    @Test fun cadaModoTemOSeuRotulo() {
        val s = CodeSource.file("AppsEscolhaActivity.kt").readText()
        val montar = s.substringAfter("private fun montar(").substringBefore("Estilo.linhaTexto(")
        for (modo in listOf("MODO_JOGOS", "MODO_VISITA", "MODO_HOSPEDE", "MODO_DELEGAR"))
            assertTrue("$modo sem rótulo próprio em montar()", Regex("""modo == $modo -> if \(marcado\(pacote\)\)""").containsMatchIn(montar))
        assertTrue(Regex("""MODO_HOSPEDE -> [^\n]*R\.string\.hos_app_limpa[^\n]*R\.string\.hos_app_fica""").containsMatchIn(montar))
    }
}
