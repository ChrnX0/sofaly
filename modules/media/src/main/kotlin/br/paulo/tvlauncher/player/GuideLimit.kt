package br.paulo.tvlauncher.player

/**
 * O teto de linhas do guia sem deixar canal de fora (Codex, #2339). O XMLTV costuma vir canal por canal: guardando 32 h, um
 * guia de meia em meia hora com 3.000 canais encheria o banco antes do fim do arquivo e os últimos canais ficariam vazios.
 * Só o miolo (até [miolo], as [GuiaConsulta.HORAS_MIN] horas de sempre) tem lugar garantido. A cauda, de [miolo] até [ate],
 * usa o que sobra: ao bater no teto, ela perde metade das horas em TODOS os canais ([cortar] apaga do banco o que começa a
 * partir da hora dada e diz quantas linhas saíram), até caber ou acabar.
 */
class LimiteGuia(val miolo: Long, ate: Long, private val max: Int, private val cortar: (Long) -> Int) {
    var ate = maxOf(ate, miolo); private set
    var linhas = 0; private set
    private var linhasMiolo = 0

    /** Quantos programas do miolo ainda cabem: o teto de quem lê o arquivo. A cauda não conta, ela cede o lugar. */
    val resta get() = max - linhasMiolo

    /** Guarda este programa? true = já contado, quem chama grava. */
    fun aceita(p: Programa): Boolean {
        if (p.inicio >= ate) return false
        while (linhas >= max && ate > miolo) {
            val metade = miolo + (ate - miolo) / 2
            ate = if (metade - miolo < HORA_MS) miolo else metade
            linhas -= cortar(ate)
        }
        if (linhas >= max || p.inicio >= ate) return false
        linhas++
        if (p.inicio < miolo) linhasMiolo++
        return true
    }

    /** Uma tentativa de download: se falhar, o banco desfaz o lote e a conta volta junto. */
    fun <T> lote(bloco: () -> T): T {
        val a = ate; val l = linhas; val m = linhasMiolo
        return runCatching(bloco).onFailure { ate = a; linhas = l; linhasMiolo = m }.getOrThrow()
    }

    private companion object { const val HORA_MS = 3_600_000L }
}
