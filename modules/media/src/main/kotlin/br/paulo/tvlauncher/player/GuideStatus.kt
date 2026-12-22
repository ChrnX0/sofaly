package br.paulo.tvlauncher.player

import br.paulo.tvlauncher.ClockAge
import br.paulo.tvlauncher.resources.R

/** Por que o último download do guia não trouxe nada. Guardado em guia.tentativa: vale para a HOME e para o :player. */
enum class FalhaGuia {
    /** A TV estava sem internet: a rede voltar já é motivo para tentar de novo. */
    SEM_INTERNET,
    /** Havia internet e o servidor do guia não respondeu, recusou ou mandou lixo: insistir não ajuda, espera 1 h. */
    SERVIDOR;

    companion object {
        const val ESPERA_MS = 3_600_000L

        fun ler(texto: String?): FalhaGuia? = entries.firstOrNull { it.name == texto?.trim() }

        /** Já dá para baixar de novo? Sem internet de volta ou com falha do servidor, só depois de [ESPERA_MS]. */
        fun podeTentar(falha: FalhaGuia?, ultima: Long, agora: Long, internet: () -> Boolean): Boolean =
            ClockAge.of(ultima, agora) >= ESPERA_MS || (falha == SEM_INTERNET && internet())
    }
}

/** O que a TV ao vivo sabe do guia agora: decide o que dizer no canal que está sem programa. */
enum class EstadoGuia {
    PRONTO, BAIXANDO, FALHOU;

    /** Canal sem id de guia nunca terá programa, com ou sem download. [curto]: a grade, onde a linha já diz o canal. */
    fun semPrograma(c: Canal, curto: Boolean): Int = when {
        c.guiaId.isNotEmpty() && this == BAIXANDO -> R.string.player_guia_carregando
        c.guiaId.isNotEmpty() && this == FALHOU -> R.string.player_guia_falhou
        curto -> R.string.player_sem_guia_curto
        else -> R.string.player_sem_guia
    }
}
