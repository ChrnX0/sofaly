package br.paulo.tvlauncher.network

/**
 * "Pausar o bloqueio por 5 minutos" da conta AdGuard DNS do dono (01/12/2026; ideia do complemento de bloqueio do
 * cleanyourtv). Porquê: um app ou site não abre porque o DNS bloqueou algo que ele precisa, e a pessoa não tinha saída
 * rápida. Para quê: um OK libera por 5 minutos e o bloqueio volta sozinho. Como: a TV volta ao DNS de antes, guarda
 * "pausada até" (AdGuardStore) e um alarme devolve o DNS do AdGuard (AdGuardTv.retomar).
 *
 * Aqui só a regra pura, testada no PC (AdGuardPauseTest): o relógio decide se a pausa ainda vale.
 */
object AdGuardPause {
    /** Duração fixa da pausa. Também é o teto: nada pausa por mais do que isto. */
    const val PAUSA_MS = 5 * 60_000L
    /** Pausa mais curta aceita (um pedido com duração absurda vira pelo menos isto). */
    private const val MINIMO_MS = 60_000L

    sealed class Estado {
        /** Sem pausa: o bloqueio vale. */
        object Ativa : Estado()
        /** Pausada; faltam [faltaMs] para o bloqueio voltar. */
        class Pausada(val faltaMs: Long) : Estado()
        /** Havia pausa, mas já passou da hora (ou o relógio andou para trás): é preciso voltar a bloquear. */
        object Venceu : Estado()
    }

    /**
     * Estado da pausa agora. Porquê: o alarme pode não tocar (TV desligada, Doze) e o relógio pode mudar; quem olha
     * (boot, painel, Diagnóstico) decide por esta regra. Uma pausa que ainda falta MAIS do que [PAUSA_MS] só existe se
     * o relógio voltou para trás: trata como vencida, para o bloqueio nunca ficar desligado por horas.
     */
    fun estado(agora: Long, pausadaAte: Long?): Estado {
        if (pausadaAte == null || pausadaAte <= 0L) return Estado.Ativa
        val falta = pausadaAte - agora
        return if (falta <= 0L || falta > PAUSA_MS) Estado.Venceu else Estado.Pausada(falta)
    }

    /** Até quando pausar, a partir de [agora]. A duração fica entre 1 minuto e [PAUSA_MS], para nunca passar do teto. */
    fun ate(agora: Long, duracaoMs: Long = PAUSA_MS): Long = agora + duracaoMs.coerceIn(MINIMO_MS, PAUSA_MS)
}
