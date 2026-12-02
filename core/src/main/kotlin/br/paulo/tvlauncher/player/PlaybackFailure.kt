package br.paulo.tvlauncher.player

/**
 * O que o player de filmes e séries faz quando o vídeo não abre (caça 02/12/2026, build 483706 na Sala): um filme do
 * Xtream cujo endereço respondia 404 ficava só com o título e "0:00". O 404 era tratado como queda de rede: o Media3
 * pedia o arquivo 4 vezes, a tela pedia de novo mais 3 vezes (2, 4 e 8 s), cada uma com mais 4 pedidos, e só depois de
 * uns 30 s (pela conta) aparecia uma linha de texto sem botão. Agora quem decide é esta regra pura (PlaybackFailureTest); a tela
 * (VodActivity) só mostra a caixa da [Kind] com "Sair" e "Tentar de novo".
 *
 * Os números de erro são os de PlaybackException (copiados, para o teste não precisar do Media3).
 */
object PlaybackFailure {

    /** PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND: arquivo local, da pasta da rede ou do pendrive que não existe. */
    const val ERROR_FILE_NOT_FOUND = 2005

    /** PlaybackException.ERROR_CODE_IO_NO_PERMISSION: o arquivo existe, mas não deixam ler. */
    const val ERROR_NO_PERMISSION = 2006

    /** Por que o vídeo não tocou; cada uma tem uma frase e uma causa na tela (vod_fail_<kind>_title / _cause). */
    enum class Kind {
        /** O servidor diz que o arquivo não existe (404, 410) ou o arquivo sumiu da pasta: pedir de novo não adianta. */
        GONE,
        /** O servidor recusou (401, 403, outros 4xx; 458 e 512 do Xtream): conta vencida ou limite de telas. */
        REFUSED,
        /** O servidor respondeu com erro dele (5xx). */
        SERVER,
        /** Sem resposta: sem conexão, tempo esgotado, endereço que não existe. */
        NETWORK,
        /** O arquivo chegou, mas a TV não consegue tocar (estragado, formato, decodificador). */
        UNPLAYABLE,
    }

    /** [retryInMs] = esperar e pedir de novo (mostrando "tentando de novo"); null = parou: mostrar a caixa de [kind]. */
    data class Decision(val retryInMs: Long?, val kind: Kind) {
        val fatal: Boolean get() = retryInMs == null
    }

    /**
     * Respostas HTTP que nunca melhoram pedindo de novo: o arquivo não está lá. Valem também para as tentativas do
     * próprio Media3 (VodLoadPolicy), que sem isso pedia o mesmo 404 quatro vezes antes de avisar a tela.
     */
    fun noRetry(httpStatus: Int?): Boolean = httpStatus == 404 || httpStatus == 410

    /** O tipo da falha pelo código do Media3 e, quando houve resposta, o status HTTP dela. */
    fun kind(errorCode: Int, httpStatus: Int?): Kind = when {
        noRetry(httpStatus) || errorCode == ERROR_FILE_NOT_FOUND -> Kind.GONE
        httpStatus == 512 -> Kind.REFUSED   // Xtream: conta bloqueada (o mesmo que Falhas.doPlayer chama de lista)
        httpStatus != null && httpStatus in 500..599 -> Kind.SERVER
        httpStatus != null && httpStatus in 400..499 -> Kind.REFUSED
        errorCode == ERROR_NO_PERMISSION -> Kind.REFUSED
        FimDoVideo.erroDeRede(errorCode) -> Kind.NETWORK
        else -> Kind.UNPLAYABLE
    }

    /**
     * Decide a tentativa número [attempt] (1, 2, 3...). Arquivo que não existe para na hora. O resto que vem da rede
     * (403 de limite de telas que se solta, 5xx, sem resposta) segue as 3 tentativas de sempre ([FimDoVideo.esperaAntes])
     * e depois para. Erro que não é de rede (formato, decodificador) para na hora, como antes.
     */
    fun decide(errorCode: Int, httpStatus: Int?, attempt: Int): Decision {
        val k = kind(errorCode, httpStatus)
        val wait = if (k == Kind.GONE) null else FimDoVideo.esperaAntes(attempt, FimDoVideo.erroDeRede(errorCode))
        return Decision(wait, k)
    }

    /** Nome do texto na tela para [kind]: "title" (a frase) ou "cause" (a causa provável). */
    fun messageKey(kind: Kind, part: String): String = "vod_fail_${kind.name.lowercase()}_$part"
}
