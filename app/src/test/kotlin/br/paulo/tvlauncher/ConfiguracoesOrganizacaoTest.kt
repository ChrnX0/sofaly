package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Reorganização das Configurações e o fim do card "Ocultos" na HOME (14/11/2026). Conferência no código-fonte. */
class ConfiguracoesOrganizacaoTest {
    /** O dono não quer um card "Ocultos (N)" na tela inicial: os ocultos voltam por Configurações > Tela inicial. */
    @Test fun homeNaoGanhaCardDeOcultos() =
        assertFalse(CodeSource.file("MainActivity.kt").readText().contains("entradas.add(Entrada.Ocultos"))

    /** ABA_CONTA e ABA_AVANCADO apontam para as abas certas na lista (outras telas abrem por esses índices). */
    @Test fun indicesDasAbasBatemComALista() {
        val t = CodeSource.file("ConfigLauncherActivity.kt").readText()
        val inicio = "val abas: List<Aba> by lazy {"
        assertTrue("lista das abas não achada", t.contains(inicio))
        val lista = t.substringAfter(inicio).substringBefore("\n        )")
        val montadores = Regex("""this::(\w+)\)""").findAll(lista).map { it.groupValues[1] }.toList()
        assertEquals(9, montadores.size)
        assertEquals("abaConta", montadores[ConfigLauncherActivity.ABA_CONTA])
        assertEquals("abaAvancado", montadores[ConfigLauncherActivity.ABA_AVANCADO])
        // Ajuda (14/11/2026) logo antes do Avançado, que continua a última.
        assertEquals("abaAjuda", montadores[ConfigLauncherActivity.ABA_AVANCADO - 1])
        assertEquals(montadores.size - 1, ConfigLauncherActivity.ABA_AVANCADO)
    }
}
