package br.paulo.tvlauncher.player

/**
 * O que o player de filmes e séries faz quando o vídeo não abre (caça 02/12/2026, build 483706 na Sala): um filme do
 * Xtream cujo endereço respondia 404 ficava só com o título e "0:00". O 404 era tratado como queda de rede: o Media3
 * pedia o arquivo 4 vezes, a tela pedia de novo mais 3 vezes (2, 4 e 8 s), cada uma com mais 4 pedidos, e só depois de
 * uns 30 s (pela conta) aparecia uma linha de texto sem botão. Agora quem decide é esta regra pura (PlaybackFailureTest); a tela
 * (VodActivity) só mostra a caixa da [Kind] com "Sair" e "Tentar de novo".
 *
 * [started] = o vídeo já chegou a tocar (o 1º STATE_READY). Depois disso um 404 é de um pedaço (segmento do HLS do
 * Xtream .m3u8 ou do transcode do Plex/Jellyfin) que falhou de passagem, não do filme: segue as tentativas de sempre.
 *
 * Os números de erro são os de PlaybackException (copiados, para o teste não precisar do Media3).
 */
object PlaybackFailure {

    /** PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE: o servidor mandou outra coisa (página, texto). */
    const val ERROR_INVALID_CONTENT_TYPE = 2003

    /** PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND: arquivo local, da pasta da rede ou do pendrive que não existe. */
    const val ERROR_FILE_NOT_FOUND = 2005

    /** PlaybackException.ERROR_CODE_IO_NO_PERMISSION: o arquivo existe, mas não deixam ler. */
    const val ERROR_NO_PERMISSION = 2006

    /** PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED: http sem TLS que o sistema não deixa abrir. */
    const val ERROR_CLEARTEXT_NOT_PERMITTED = 2007

    /** PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE: o arquivo é menor do que o ponto pedido. */
    const val ERROR_READ_POSITION_OUT_OF_RANGE = 2008

    /** Erros de entrada e saída (2xxx) que pedir de novo não muda: o mesmo pedido dá a mesma resposta. */
    private val IO_UNPLAYABLE = setOf(ERROR_INVALID_CONTENT_TYPE, ERROR_CLEARTEXT_NOT_PERMITTED, ERROR_READ_POSITION_OUT_OF_RANGE)

    /** Por que o vídeo não tocou; cada uma tem uma frase e uma causa na tela (vod_fail_<kind>_title / _cause). */
    enum class Kind {
        /** O servidor diz que o arquivo não existe (404, 410) ou o arquivo sumiu da pasta: pedir de novo não adianta. */
        GONE,
        /** O servidor recusou (401, 403, outros 4xx; 458 e 512 do Xtream): conta vencida ou limite de telas. */
        REFUSED,
        /** O servidor respondeu com erro dele (5xx; ou 404 de um pedaço com o vídeo já tocando). */
        SERVER,
        /** Sem resposta: sem conexão, tempo esgotado, endereço que não existe. */
        NETWORK,
        /** O arquivo chegou, mas a TV não consegue tocar (estragado, formato, decodificador, tipo errado, http sem TLS). */
        UNPLAYABLE,
    }

    /** [retryInMs] = esperar e pedir de novo (mostrando "tentando de novo"); null = parou: mostrar a caixa de [kind]. */
    data class Decision(val retryInMs: Long?, val kind: Kind) {
        val fatal: Boolean get() = retryInMs == null
    }

    /** 404/410: o servidor diz que o endereço não existe. */
    fun gone(httpStatus: Int?): Boolean = httpStatus == 404 || httpStatus == 410

    /** 401 (senha errada) e 512 (Xtream: conta bloqueada): pedir de novo dá a mesma recusa. 403 e 458 não (limite de telas se solta). */
    fun accountRefused(httpStatus: Int?): Boolean = httpStatus == 401 || httpStatus == 512

    /**
     * Respostas HTTP que nunca melhoram pedindo de novo. Valem também para as tentativas do próprio Media3
     * (VodLoadPolicy), que sem isso pedia o mesmo endereço quatro vezes antes de avisar a tela. 404/410 só antes de o
     * vídeo tocar ([started] false): com ele tocando é um pedaço do HLS, e esse merece as tentativas.
     */
    fun noRetry(httpStatus: Int?, started: Boolean): Boolean = accountRefused(httpStatus) || (!started && gone(httpStatus))

    /** O tipo da falha pelo código do Media3 e, quando houve resposta, o status HTTP dela. */
    fun kind(errorCode: Int, httpStatus: Int?, started: Boolean = false): Kind = when {
        gone(httpStatus) -> if (started) Kind.SERVER else Kind.GONE
        errorCode == ERROR_FILE_NOT_FOUND -> Kind.GONE
        accountRefused(httpStatus) -> Kind.REFUSED   // 512 antes do 5xx: o mesmo que Falhas.doPlayer chama de lista
        httpStatus != null && httpStatus in 500..599 -> Kind.SERVER
        httpStatus != null && httpStatus in 400..499 -> Kind.REFUSED
        errorCode == ERROR_NO_PERMISSION -> Kind.REFUSED
        errorCode in IO_UNPLAYABLE -> Kind.UNPLAYABLE
        FimDoVideo.erroDeRede(errorCode) -> Kind.NETWORK
        else -> Kind.UNPLAYABLE
    }

    /**
     * Decide a tentativa número [attempt] (1, 2, 3...). Arquivo que não existe (antes de tocar), arquivo local sem
     * permissão de leitura (2006), conta recusada (401, 512) e o que a TV não toca param na hora. O resto que vem da rede (403/458 de limite de telas que se solta, 5xx,
     * sem resposta, 404 de um pedaço com o vídeo tocando) segue as 3 tentativas de sempre ([FimDoVideo.esperaAntes]) e
     * depois para.
     */
    fun decide(errorCode: Int, httpStatus: Int?, attempt: Int, started: Boolean = false): Decision {
        val k = kind(errorCode, httpStatus, started)
        // 2006 sem resposta HTTP = arquivo local (pendrive, pasta da rede) que o sistema não deixa ler: pedir de novo não muda.
        val semPermissao = errorCode == ERROR_NO_PERMISSION && httpStatus == null
        val stop = k == Kind.GONE || k == Kind.UNPLAYABLE || semPermissao || noRetry(httpStatus, started)
        val wait = if (stop) null else FimDoVideo.esperaAntes(attempt, FimDoVideo.erroDeRede(errorCode))
        return Decision(wait, k)
    }

    /**
     * Fonte que é do próprio dono (pendrive, pasta da rede, FTP/SFTP, WebDAV), não de um provedor: a causa na tela não
     * fala de provedor nem de conta vencida. Pelo endereço que o app guarda (FontesMidia), antes de virar o de verdade.
     */
    fun localSource(url: String?): Boolean {
        val u = url?.lowercase() ?: return false
        return LOCAL_SCHEMES.any { u.startsWith(it) }
    }

    private val LOCAL_SCHEMES = listOf("file://", "content://", "smb://", "arq://", "webdav://")

    /** Os textos que têm versão neutra para a fonte do próprio dono ([localSource]); os outros já servem aos dois. */
    private val LOCAL_VARIANTS = setOf(Kind.GONE to "title", Kind.GONE to "cause", Kind.REFUSED to "cause",
        Kind.SERVER to "cause", Kind.NETWORK to "cause")

    /** Nome do texto na tela para [kind]: "title" (a frase) ou "cause" (a causa provável); [local] = [localSource]. */
    fun messageKey(kind: Kind, part: String, local: Boolean = false): String =
        "vod_fail_${kind.name.lowercase()}_$part" + if (local && (kind to part) in LOCAL_VARIANTS) "_local" else ""
}
