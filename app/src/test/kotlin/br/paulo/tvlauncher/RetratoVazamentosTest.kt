package br.paulo.tvlauncher

import org.junit.Assume.assumeTrue
import org.junit.Test
import shark.AndroidObjectInspectors
import shark.AndroidReferenceMatchers
import shark.FilteringLeakingObjectFinder
import shark.HeapAnalysisSuccess
import shark.HeapAnalyzer
import shark.HprofHeapGraph.Companion.openHeapGraph
import shark.OnAnalysisProgressListener
import java.io.File
import java.util.zip.GZIPInputStream

/**
 * Lê o retrato da TV (`EXTRAS --es o retrato`, heap dump de dentro do app; caça de vazamento, 04/12/2026) com o Shark
 * e escreve em app/build/retrato-vazamentos.txt quem segura cada tela já destruída (a HOME recriada da Sala, as
 * Configurações...), com as regras de vazamentos conhecidos do Android. Só roda com -Pretrato=<arquivo .hprof ou
 * .hprof.gz>; sem ele, é pulado.
 *
 *     adb pull /sdcard/Android/data/tv.sofaly.launcher/files/diag/<retrato>.gz /tmp/
 *     ./gradlew :app:testReleaseUnitTest --tests '*RetratoVazamentosTest*' -Pretrato=/tmp/<retrato>.gz
 *
 * O retrato tem dados privados (PIN cifrado, contas, tokens na memória): fica fora do repositório e dos arquivos do
 * projeto, e se apaga depois (`retrato_apagar` na TV). O relatório só tem nomes de classes e campos.
 */
class RetratoVazamentosTest {
    @Test fun quemSeguraAsTelasDestruidas() {
        val caminho = System.getProperty("retrato").orEmpty()
        assumeTrue("sem -Pretrato=<arquivo>", caminho.isNotEmpty())
        val origem = File(caminho)
        val hprof = if (origem.name.endsWith(".gz")) {
            File.createTempFile("retrato", ".hprof").also { t -> GZIPInputStream(origem.inputStream()).use { i -> t.outputStream().use { i.copyTo(it) } } }
        } else origem
        try {
            val r = hprof.openHeapGraph().use { g ->
                HeapAnalyzer(OnAnalysisProgressListener.NO_OP).analyze(hprof, g,
                    FilteringLeakingObjectFinder(AndroidObjectInspectors.appLeakingObjectFilters),
                    AndroidReferenceMatchers.appDefaults, computeRetainedHeapSize = true,
                    objectInspectors = AndroidObjectInspectors.appDefaults)
            }
            val saida = File(System.getProperty("user.dir"), "build/retrato-vazamentos.txt")
            saida.writeText(r.toString())
            println("retrato: ${(r as? HeapAnalysisSuccess)?.applicationLeaks?.size ?: "?"} vazamentos de app -> $saida")
        } finally { if (hprof !== origem) hprof.delete() }
    }
}
