package br.paulo.tvlauncher

import br.paulo.tvlauncher.panel.PainelSaude
import org.junit.Assert.assertEquals
import org.junit.Test

class PainelSaudeTest {
    @Test fun meminfoEmBytes() {
        val m = PainelSaude.lerMeminfo("MemTotal:        2000000 kB\nSwapTotal:       1048572 kB\nSwapFree:          10240 kB\nHugePages_Total:       0\n")
        assertEquals(1048572L * 1024, m["SwapTotal"])
        assertEquals(10240L * 1024, m["SwapFree"])
        assertEquals(null, m["HugePages_Total"])
    }

    @Test fun zonasEmMilesimosEGraus() {
        val z = PainelSaude.lerZonas("cpu-thermal 52300\ngpu 48\nsensor quebrado -273000\nvazio 0\nsem valor\n")
        assertEquals(listOf("cpu-thermal" to 52.3, "gpu" to 48.0), z)
    }

    @Test fun maioresProcessosDaSecaoPss() {
        val saida = """
Applications Memory Usage (in Kilobytes):
Uptime: 123 Realtime: 456

Total PSS by process:
    210,345K: com.google.android.apps.tv.launcherx (pid 1234 / activities)
     98,001K: system (pid 600)
    150,200K: com.onestream.player (pid 2222 / activities)
      5,100K: br.paulo.tvlauncher:outro (pid 3333)

Total PSS by OOM adjustment:
    500,000K: Native
""".trimIndent()
        val l = PainelSaude.maioresProcessos(saida, 3)
        assertEquals(listOf("com.google.android.apps.tv.launcherx", "com.onestream.player", "system"), l.map { it.nome })
        assertEquals(210345L, l[0].kb)
    }

    @Test fun maioresProcessosComColunaDeSwap() {
        // Formato do "dumpsys meminfo -S" da Sala (11/11/2026): RSS antes, PSS depois, com "( N in swap)" no fim.
        val saida = """
Total RSS by process:
    174,572K: br.paulo.tvlauncher (pid 7840 / activities)

Total PSS by process:
    112,363K: system (pid 664)                                             (   12,791K in swap)
    111,164K: br.paulo.tvlauncher (pid 7840 / activities)                  (      409K in swap)

Total PSS by OOM adjustment:
""".trimIndent()
        val l = PainelSaude.maioresProcessos(saida, 5)
        assertEquals(listOf("system", "br.paulo.tvlauncher"), l.map { it.nome })
        assertEquals(111164L, l[1].kb)
    }

    @Test fun cpuPorProcessoDoDumpsys() {
        val saida = """
Load: 3.2 / 3.1 / 3.0
CPU usage from 61234ms to 1234ms ago (2026-11-22 10:00:00.000 to 2026-11-22 10:01:00.000):
  12% 1234/com.onestream.player: 8% user + 4% kernel / faults: 100 minor
  5.1% 600/system_server: 3% user + 2.1% kernel
  0.3% 99/kworker/u8:1: 0% user + 0.3% kernel
  2% 1240/com.onestream.player: 1% user + 1% kernel
  7% 1300/com.google.android.gms:persistent: 5% user + 2% kernel / faults: 3 minor
45% TOTAL: 30% user + 15% kernel
""".trimIndent()
        val m = PainelSaude.cpuPorProcesso(saida)
        assertEquals(14.0, m["com.onestream.player"]!!, 0.01)
        assertEquals(5.1, m["system_server"]!!, 0.01)
        // Processo com dois-pontos no nome: o mesmo nome da lista da memória, senão ele sai sem uso de processador.
        assertEquals(7.0, m["com.google.android.gms:persistent"]!!, 0.01)
        assertEquals(null, m["TOTAL"])
    }

    @Test fun pesadosJuntaMemoriaEProcessador() {
        val todos = listOf(PainelSaude.Processo("a", 900), PainelSaude.Processo("b", 800), PainelSaude.Processo("c", 10),
            PainelSaude.Processo("d", 5), PainelSaude.Processo("e", 1))
        val l = PainelSaude.pesados(todos, mapOf("c" to 30.0, "d" to 0.5, "a" to 50.0, "e" to 2.0), 2, 5)
        assertEquals(listOf("a", "b", "c", "e"), l.map { it.nome })   // d (0,5%) fica fora; a não repete
    }
}
