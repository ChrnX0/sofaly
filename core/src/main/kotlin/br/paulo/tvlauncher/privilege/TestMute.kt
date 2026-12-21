package br.paulo.tvlauncher.privilege

/**
 * Mudo de teste com prazo (11/12/2026). Os testes de madrugada na Sala silenciam o launcher com
 * `appops set <pacote> PLAY_AUDIO deny`, e a autocura do guardião (GuardiaoShizuku.autocurar) devolve PLAY_AUDIO a allow
 * sozinha, porque um launcher mudo sem querer é o defeito de 17/11/2026 (TV ao vivo, filmes e despertador sem som).
 * A marca diz à autocura "este mudo é de propósito, até tal hora": enquanto vale, ela não mexe no PLAY_AUDIO; vencida,
 * o conserto volta a valer sozinho, então um teste esquecido não deixa a casa muda.
 * Marcar: `EXTRAS --es o test_mute --ei minutos N` (N de 1 a [MAX_MINUTES]; 0 tira a marca); ler: sem `minutos`.
 * Com o shell emprestado ligado o adb recusa (RegrasEmprestimo); use a ferramenta `test_mute` do MCP (OAuth).
 */
object TestMute {
    /** Teto do prazo: uma madrugada inteira (22h às 8h) com folga. */
    const val MAX_MINUTES = 12 * 60
    private const val MAX_MS = MAX_MINUTES * 60_000L

    /** O fim da marca para [minutes] a partir de [nowMs] (relógio de parede, sobrevive ao reboot); null tira a marca. */
    fun until(nowMs: Long, minutes: Int): Long? =
        if (minutes <= 0) null else nowMs + minutes.coerceAtMost(MAX_MINUTES) * 60_000L

    /**
     * A marca [untilMs] ainda vale em [nowMs]? Também não vale se faltar mais que o teto: o relógio da TV pula no boot
     * (~5 s, às vezes horas antes de a rede acertar a hora) e uma marca "no futuro distante" não pode deixar a TV muda.
     */
    fun active(untilMs: Long, nowMs: Long): Boolean = untilMs > nowMs && untilMs - nowMs <= MAX_MS
}
