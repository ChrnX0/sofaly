package br.paulo.tvlauncher.observer

import br.paulo.tvlauncher.takeSafe
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Regras puras do PlayerExits (:system): quais saídas do processo ":player" que o Android guardou
 * (ApplicationExitInfo, Android 11+) viram uma entrada no registro de erros, e o texto dela.
 *
 * Por quê (caça 02/12/2026, "Gravar 1 hora" fechava o player sem erro registrado): o RegistroErros só vê exceção Java que
 * sobe até o tratador. Queda nativa (FfExtrator/libavformat, decoder), o lmkd matando por memória e travada (ANR) não
 * passam por ele, e a causa ficou num palpite. Com isto, a próxima saída diz o motivo de verdade.
 *
 * Sem Android de propósito (teste JVM: PlayerExitRulesTest). Os números dos motivos são os do ApplicationExitInfo.
 */
object PlayerExitRules {
    // ApplicationExitInfo.REASON_* (estáveis, parte da API pública).
    const val UNKNOWN = 0
    const val EXIT_SELF = 1
    const val SIGNALED = 2
    const val LOW_MEMORY = 3
    const val CRASH = 4
    const val CRASH_NATIVE = 5
    const val ANR = 6
    const val INITIALIZATION_FAILURE = 7
    const val PERMISSION_CHANGE = 8
    const val EXCESSIVE_RESOURCE_USAGE = 9
    const val USER_REQUESTED = 10
    const val USER_STOPPED = 11
    const val DEPENDENCY_DIED = 12
    const val OTHER = 13
    const val FREEZER = 14
    const val PACKAGE_STATE_CHANGE = 15
    const val PACKAGE_UPDATED = 16

    /** ActivityManager.RunningAppProcessInfo.IMPORTANCE_PERCEPTIBLE: até aqui a pessoa via ou ouvia (player, gravação). */
    const val IMPORTANCE_PERCEPTIBLE = 230

    /** Quantas saídas pedir ao Android de cada vez (ele guarda poucas por app). */
    const val MAX_LIDAS = 16

    /** Na primeira leitura (sem marca guardada), só as dos últimos dias: o histórico velho não ajuda e lotaria a lista. */
    const val PRIMEIRA_LEITURA_MS = 3L * 24 * 60 * 60 * 1000

    /** Uma queda Java já gravada pelo tratador do próprio :player, perto deste horário, não entra de novo. */
    const val JANELA_JAVA_ANTES_MS = 15_000L
    const val JANELA_JAVA_DEPOIS_MS = 2_000L

    /** Uma saída, só com o que importa (copiado do ApplicationExitInfo). Memória em KB, como o Android dá. */
    data class Saida(
        val quando: Long,
        val processo: String,
        val motivo: Int,
        val importancia: Int,
        val status: Int,
        val descricao: String?,
        val pssKb: Long,
        val rssKb: Long,
    )

    fun nomeDoMotivo(motivo: Int): String = when (motivo) {
        UNKNOWN -> "UNKNOWN"
        EXIT_SELF -> "EXIT_SELF"
        SIGNALED -> "SIGNALED"
        LOW_MEMORY -> "LOW_MEMORY"
        CRASH -> "CRASH"
        CRASH_NATIVE -> "CRASH_NATIVE"
        ANR -> "ANR"
        INITIALIZATION_FAILURE -> "INITIALIZATION_FAILURE"
        PERMISSION_CHANGE -> "PERMISSION_CHANGE"
        EXCESSIVE_RESOURCE_USAGE -> "EXCESSIVE_RESOURCE_USAGE"
        USER_REQUESTED -> "USER_REQUESTED"
        USER_STOPPED -> "USER_STOPPED"
        DEPENDENCY_DIED -> "DEPENDENCY_DIED"
        OTHER -> "OTHER"
        FREEZER -> "FREEZER"
        PACKAGE_STATE_CHANGE -> "PACKAGE_STATE_CHANGE"
        PACKAGE_UPDATED -> "PACKAGE_UPDATED"
        else -> "REASON_$motivo"
    }

    fun doPlayer(processo: String?) = processo != null && processo.endsWith(":player")

    /**
     * A saída é anormal? Queda (Java ou nativa), travada, falha ao abrir e excesso de recurso, sempre. Memória (lmkd) e
     * sinal só com o :player à vista ou tocando (no fundo, o Android matar por memória é o normal). Sair sozinho,
     * atualização, parada pelo usuário etc. não.
     */
    fun anormal(motivo: Int, importancia: Int): Boolean = when (motivo) {
        CRASH, CRASH_NATIVE, ANR, INITIALIZATION_FAILURE, EXCESSIVE_RESOURCE_USAGE -> true
        LOW_MEMORY, SIGNALED -> importancia in 1..IMPORTANCE_PERCEPTIBLE
        else -> false
    }

    /**
     * As saídas novas do :player para registrar, da mais velha para a mais nova. [ultimaVista] é a marca guardada (0 =
     * nunca leu); [errosGravados] são os horários das entradas que o registro já tem (uma queda Java gravada pelo
     * tratador do próprio :player não entra em dobro).
     */
    fun novas(saidas: List<Saida>, ultimaVista: Long, agora: Long, errosGravados: List<Long>): List<Saida> {
        val desde = if (ultimaVista > 0) ultimaVista else agora - PRIMEIRA_LEITURA_MS
        return saidas.asSequence()
            .filter { it.quando > desde && doPlayer(it.processo) && anormal(it.motivo, it.importancia) }
            .filterNot { s -> s.motivo == CRASH && errosGravados.any { it in (s.quando - JANELA_JAVA_ANTES_MS)..(s.quando + JANELA_JAVA_DEPOIS_MS) } }
            .distinctBy { it.quando to it.processo }
            .sortedBy { it.quando }
            .toList()
    }

    /** O começo do tipo na linha "Erro:" das entradas que vêm daqui (ProcessExit_CRASH_NATIVE...). */
    const val PREFIXO = "ProcessExit_"

    /**
     * A entrada do registro de erros (pelo [resumo], o texto depois de "Erro: ") conta como queda da versão? É o que o
     * relatório de compatibilidade ("estável") e o "Relatar um problema" contam. Exceção Java (qualquer resumo que não
     * venha daqui) sim. Das saídas do :player, só queda e travada: CRASH (sem a entrada Java do tratador, que o [novas]
     * já não duplica), CRASH_NATIVE e ANR, que nada mais conta nesse relatório. Memória (lmkd), sinal (inclusive o
     * killProcess da migração de pacote), excesso de recurso e falha ao abrir ficam no registro para o Diagnóstico, mas
     * não marcam a versão como instável.
     */
    fun contaComoQueda(resumo: String): Boolean {
        if (!resumo.startsWith(PREFIXO)) return true
        val nome = resumo.removePrefix(PREFIXO).substringBefore(':').trim()
        return nome == nomeDoMotivo(CRASH) || nome == nomeDoMotivo(CRASH_NATIVE) || nome == nomeDoMotivo(ANR)
    }

    /** A marca para guardar depois desta leitura: a saída mais nova vista (qualquer motivo), nunca para trás. */
    fun marca(saidas: List<Saida>, ultimaVista: Long): Long = maxOf(ultimaVista, saidas.maxOfOrNull { it.quando } ?: 0L)

    /**
     * O texto da entrada, no formato do RegistroErros (o Diagnóstico, o `ERROS` e o ErrosFiltrados leem as mesmas
     * linhas). A linha "Erro:" leva o motivo no nome do tipo (ProcessExit_CRASH_NATIVE), que é o que o filtro do MCP
     * guarda; a descrição do Android vai depois, como a mensagem de uma exceção.
     */
    fun texto(s: Saida, versao: String, aparelho: String): String = buildString {
        val nome = nomeDoMotivo(s.motivo)
        append("Quando: ").append(SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.US).format(Date(s.quando))).append('\n')
        append("Versão do launcher: ").append(versao).append('\n')
        append("Aparelho: ").append(aparelho).append('\n')
        append("Thread: ").append(s.processo).append(" (saída registrada pelo Android)\n")
        val desc = s.descricao?.lineSequence()?.firstOrNull()?.trim()?.take(160)
        append("Erro: ").append(PREFIXO).append(nome).append(if (desc.isNullOrEmpty()) "" else ": $desc").append("\n\n")
        append("Motivo: ").append(nome).append(" (").append(s.motivo).append(')')
        if (s.motivo == CRASH_NATIVE || s.motivo == SIGNALED) append(" · sinal ").append(s.status)
        else append(" · status ").append(s.status)
        append('\n')
        append("Importância: ").append(s.importancia).append(if (s.importancia in 1..IMPORTANCE_PERCEPTIBLE) " (à vista ou tocando)" else " (no fundo)").append('\n')
        append("Memória: pss ").append(mb(s.pssKb)).append(" · rss ").append(mb(s.rssKb)).append('\n')
        if (!s.descricao.isNullOrBlank()) append("Descrição: ").append(s.descricao.takeSafe(500).replace('\n', ' ')).append('\n')
    }

    private fun mb(kb: Long) = if (kb <= 0) "?" else "${(kb + 512) / 1024} MB"
}
