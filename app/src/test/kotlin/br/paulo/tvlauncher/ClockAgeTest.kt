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

    @Test fun elapsedNuncaAdiantaOGatilho() {
        // Reinício sem rede: o relógio volta e a marca do último reinício fica no futuro. Tem que contar como "agora".
        assertEquals(0L, ClockAge.elapsed(agora + 3_600_000L, agora))
        assertTrue(ClockAge.elapsed(agora + 3_600_000L, agora) < 30 * 60_000L)
        assertEquals(5_000L, ClockAge.elapsed(agora - 5_000, agora))
    }

    /**
     * Ninguém volta a escrever a conta solta: `agora - marca` (ou `System.currentTimeMillis() - marca`) comparado com um
     * prazo passa por [ClockAge.of] (cache, aviso, trava que pode agir de novo) ou [ClockAge.elapsed] (gatilho disruptivo).
     * Ficam de fora, com o motivo, as contas que não são "idade de uma marca nossa".
     */
    @Test fun contaSoltaDeIdadeNaoVolta() {
        val conta = Regex("""(?<![\w.])(?:System\.currentTimeMillis\(\)|(?:[msce]\.|p\.)?(?:agora|now|agoraMs|nowMs))\s*-\s*[^\n;]*?\s(<=|>=|<|>)\s""")
        // arquivo -> trecho da linha. Cada um com o porquê.
        val fora = listOf(
            "AlarmeGarantia.kt" to "previsto",          // hora AGENDADA: no futuro de propósito
            "AlarmePerdido.kt" to "",                   // idem (despertador perdido)
            "Rotinas.kt" to "",                         // idem (rotinas agendadas)
            "RelogioGatilhos.kt" to "in 1..",           // já confere a faixa
            "Retrospectiva.kt" to "in 0..",             // já confere a faixa
            "AppProfile.kt" to "in 0..",                // já confere a faixa
            "SofyExperiment.kt" to "!in 0..",           // já confere a faixa
            "LgNetcast.kt" to "Math.abs",               // diferença absoluta
            "Falhas.kt" to "abs(",                      // idem
            "SofyShare.kt" to "abs(",                   // idem
            "NightSky.kt" to "abs(",                    // idem
            "RelayCasas.kt" to "m.t",                   // hora do relógio do CELULAR, não nossa
            "RelayPairing.kt" to "",                    // idem
            "CuidarDeLonge.kt" to "agora - m <",        // hora do acontecido, mostrada só enquanto recente
            "Presenca.kt" to "(agora - desde)",         // apaga a tela: marca no futuro = presença recente (seguro)
            "DiarioRegras.kt" to "optLong(\"quando\")",  // filtro de retenção do diário
            "DesfazerRegras.kt" to "it.quando",         // filtro de retenção
            "ObserverCore.kt" to "optLong(\"at\")",      // filtro de retenção do log
        )
        val achados = CodeSource.all().flatMap { f ->
            f.readLines().withIndex().filter { (_, l) -> !l.trimStart().startsWith("*") && !l.trimStart().startsWith("//") && conta.containsMatchIn(l) }
                .filter { (_, l) -> fora.none { (a, t) -> f.name == a && t in l } }
                .map { (i, l) -> "${f.name}:${i + 1}: ${l.trim().take(120)}" }
        }.toList()
        assertTrue("use ClockAge.of(marca) ou ClockAge.elapsed(marca) (relógio que voltou deixava a marca valendo por anos):\n" +
            achados.joinToString("\n"), achados.isEmpty())
    }
}
