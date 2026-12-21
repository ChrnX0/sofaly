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
 * Partes: `adiar` (esta chave), `gpu` ([RenderWarmUp]), `fundo` (a imagem pronta da foto depois do 1º quadro,
 * PhotoBackground) e `relogio` (a barra de cima sem os 3 relógios que a ilha no canto esconde, HomeScreenBuild); várias
 * com vírgula (`adiar,gpu`). Em toda tela com a foto de fundo: `vidro` (a imagem pronta do GlassDrawable feita fora da
 * thread da tela). Também valem para o ACORDAR (lidas no começo do processo): `logo_leve` e `logo_ocioso`
 * (a saída da logo, SplashOverlay) e `quem_depois` ("Quem está vendo?" só depois da logo, HomeAmbient).
 */
object ColdOpenDefer {
    /** Arquivo com as partes desligadas da abertura, separadas por vírgula ("adiar", "gpu"). */
    const val FLAG_AB = "abertura_ab"

    @Volatile var ligado = true
        private set

    @Volatile private var desligadas: Set<String> = emptySet()

    /**
     * Lido uma vez, no começo do onCreate do app: uma tentativa de abrir um arquivo que quase nunca existe (~0,1 ms).
     * Cada parte desligada vira a marca "ab_<parte>_desligado" no relatório, para cada rodada do A/B dizer em que lado estava.
     */
    fun ler(c: Context) {
        desligadas = runCatching { partes(File(c.filesDir, FLAG_AB).readText()) }.getOrDefault(emptySet())
        ligado = "adiar" !in desligadas
        for (p in desligadas.sorted()) StartupTrace.marcar("ab_${p}_desligado")
    }

    /** As partes desligadas (WakeTrace marca cada uma no relatório do acordar). */
    fun desligadas(): Set<String> = desligadas

    /** A parte [parte] da abertura está ligada (vale o que [ler] leu no começo do processo). */
    fun ligada(parte: String): Boolean = parte !in desligadas

    /** Puro (ColdOpenDeferTest): o texto do arquivo vira as partes, sem espaços nem vazias. */
    fun partes(texto: String): Set<String> = texto.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()

    /** [bloco] depois do 1º quadro da HOME (teto [tetoMs]); com a chave desligada, na hora (como antes). */
    fun later(tetoMs: Long, bloco: () -> Unit) {
        if (ligado) AfterFirstFrame.run(tetoMs, bloco) else bloco()
    }
}
