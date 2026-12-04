package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Relógio errado (caça de 04/12/2026): a TV ligou com a data adiantada (ou alguém acertou à mão e depois voltou) e uma
 * marca ficou no futuro. Antes, `agora - marca < validade` dava negativo e a marca "valia" até o relógio alcançá-la:
 * lista de canais sem atualizar por anos, atualizador do launcher parado, aviso de chuva calado.
 */
class ClockAgeTest {
    private val agora = 1_796_000_000_000L   // dezembro de 2026

    @Test fun marcaNoPassadoTemAIdadeDeSempre() {
        assertEquals(0L, ClockAge.of(agora, agora))
        assertEquals(5_000L, ClockAge.of(agora - 5_000, agora))
        assertEquals(agora, ClockAge.of(0L, agora))   // nunca marcado: velhíssimo, como antes
    }

    @Test fun marcaNoFuturoContaComoVelha() {
        // Gravada com o relógio em 2040 e lida em 2026: antes dava "ainda vale" por 14 anos.
        val em2040 = agora + 14L * 365 * 86_400_000L
        assertEquals(Long.MAX_VALUE, ClockAge.of(em2040, agora))
        assertTrue(ClockAge.of(em2040, agora) > 6 * 3_600_000L)       // cache vencido: busca de novo
        assertTrue(!(ClockAge.of(em2040, agora) < 6 * 3_600_000L))    // "ainda fresco?" não
    }

    @Test fun folgaParaArquivoComRelogioGrosso() {
        // FAT do pendrive arredonda a hora do arquivo: segundos à frente não fazem a cópia recém-gravada parecer velha.
        assertEquals(0L, ClockAge.of(agora + 2_000, agora))
        assertEquals(0L, ClockAge.of(agora + ClockAge.FOLGA_MS, agora))
        assertEquals(Long.MAX_VALUE, ClockAge.of(agora + ClockAge.FOLGA_MS + 1, agora))
    }

    /**
     * Ninguém volta a escrever a conta solta: `System.currentTimeMillis() - marca` comparado com um prazo passa por
     * [ClockAge]. Fica de fora só o que compara com uma hora AGENDADA (pode estar no futuro de propósito).
     */
    @Test fun contaSoltaDeIdadeNaoVolta() {
        val conta = Regex("""System\.currentTimeMillis\(\)\s*-\s*[^\n;]*?\s(<=|>=|<|>)\s""")
        val agendadas = setOf("AlarmeGarantia.kt:previsto")
        val achados = CodeSource.all().flatMap { f ->
            f.readLines().withIndex().filter { (_, l) -> !l.trimStart().startsWith("*") && !l.trimStart().startsWith("//") && conta.containsMatchIn(l) }
                .filter { (_, l) -> agendadas.none { a -> f.name == a.substringBefore(':') && a.substringAfter(':') in l } }
                .map { (i, l) -> "${f.name}:${i + 1}: ${l.trim().take(120)}" }
        }.toList()
        assertTrue("use ClockAge.of(marca) (relógio que voltou deixava a marca valendo por anos):\n" + achados.joinToString("\n"), achados.isEmpty())
    }
}
