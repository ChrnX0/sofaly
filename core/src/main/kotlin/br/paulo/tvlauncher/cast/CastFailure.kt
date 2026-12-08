package br.paulo.tvlauncher.cast

/**
 * Por que uma transmissão falhou, em quatro grupos que pedem textos diferentes para o dono.
 * Porquê: todo [CastSession.State.Failed] virava "Não consegui enviar. Ela está ligada e na mesma rede?", até quando a TV
 * respondeu e só não tocou o canal, ou quando a rede de ESTA TV é que faltava, ou quando a conexão caiu no meio: o dono
 * conferia a rede da outra TV à toa.
 * Para quê: [CastFlow] e [CastAgora] escolhem o texto certo sem repetir a regra.
 * Como: [of] olha o motivo que a sessão guardou e se a TV de destino já tinha tocado. Lógica pura, testada em CastFailureTest.
 * Liga com: [CastSession] (os motivos), [CastConnection] (queda da conexão), [CastSender].
 */
object CastFailure {
    enum class Kind {
        /** Esta TV não tem rede de casa para publicar o endereço: culpa daqui, não da outra TV. */
        SEM_REDE_DA_CASA,
        /** Não achou ou não conectou ao aparelho (desligado, outra rede, sumiu da lista): o texto antigo vale. */
        NAO_ALCANCOU,
        /** Conectou e tocava, depois a conexão caiu (aparelho desligado ou saiu da rede no meio). */
        CAIU,
        /** O aparelho respondeu mas não abriu ou não tocou a mídia (formato, endereço fora do ar, app não subiu). */
        NAO_TOCOU,
    }

    /** Motivos que só existem quando o aparelho FALOU: o app não subiu, o carregamento falhou ou o receptor fechou. */
    private val DO_APARELHO = setOf("ERROR", "CLOSED", "LOAD_FAILED", "LOAD_CANCELLED", "INVALID_REQUEST", "INVALID_PLAYER_STATE", "LAUNCH_ERROR",
        "app não subiu no aparelho", "mídia não carregou")

    fun of(reason: String, tocouAntes: Boolean): Kind = when {
        reason == "SEM_REDE_DA_CASA" -> Kind.SEM_REDE_DA_CASA
        reason in DO_APARELHO -> Kind.NAO_TOCOU
        tocouAntes -> Kind.CAIU
        else -> Kind.NAO_ALCANCOU
    }

    /**
     * A palavra que o painel e o celular recebem em "situacao" para cada grupo. "falhou" segue sendo o nome do grupo
     * NAO_ALCANCOU: painel/celular antigos só conhecem ele e continuam certos (mostram o texto genérico de falha).
     */
    fun situacao(k: Kind): String = when (k) {
        Kind.SEM_REDE_DA_CASA -> "sem_rede"
        Kind.NAO_ALCANCOU -> "falhou"
        Kind.CAIU -> "perdeu"
        Kind.NAO_TOCOU -> "nao_tocou"
    }
}
