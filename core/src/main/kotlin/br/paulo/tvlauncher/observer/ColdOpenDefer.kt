package br.paulo.tvlauncher.observer

import android.content.Context
import java.io.File

/**
 * Abertura a frio, parte 4 (11/12/2026). Porquê: neste aparelho (32 bits, 4 núcleos lentos) trabalho de fundo durante a
 * abertura rouba CPU da thread principal: o A/B do #2041 (foto e datas preparadas em paralelo) deixou o 1º quadro ~40 ms
 * MAIS lento. Para quê: o 1º quadro da HOME sair antes. Como: as tarefas que não desenham nada (agendamentos, limpezas,
 * cópias, vigias, fichas dos apps) passam por [later] e esperam o 1º quadro da HOME ([AfterFirstFrame], teto em ms);
 * depois dele [later] roda na hora, então só a abertura a frio muda. Liga com: [StartupTrace] (o relatório da abertura
 * diz quando a chave está desligada) e o comando adb `EXTRAS --es o abertura_ab`.
 *
 * A/B no mesmo APK: `EXTRAS --es o abertura_ab --es desligar adiar` (vale na próxima abertura a frio; `nenhuma` religa).
 */
object ColdOpenDefer {
    /** Arquivo com as partes desligadas da abertura, separadas por vírgula (só "adiar" por enquanto). */
    const val FLAG_AB = "abertura_ab"

    @Volatile var ligado = true
        private set

    /**
     * Lido uma vez, no começo do onCreate do app: uma tentativa de abrir um arquivo que quase nunca existe (~0,1 ms).
     * Desligado = marca "ab_adiar_desligado" no relatório, para cada rodada do A/B dizer em que lado estava.
     */
    fun ler(c: Context) {
        ligado = !desligada(c, "adiar")
        if (!ligado) StartupTrace.marcar("ab_adiar_desligado")
    }

    fun desligada(c: Context, parte: String): Boolean =
        runCatching { File(c.filesDir, FLAG_AB).readText().split(',').any { it.trim() == parte } }.getOrDefault(false)

    /** [bloco] depois do 1º quadro da HOME (teto [tetoMs]); com a chave desligada, na hora (como antes). */
    fun later(tetoMs: Long, bloco: () -> Unit) {
        if (ligado) AfterFirstFrame.run(tetoMs, bloco) else bloco()
    }
}
