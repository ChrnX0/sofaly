package br.paulo.tvlauncher

import java.io.FileNotFoundException
import java.io.IOException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * A parte pura de ErroClaro (sem Context nem R), para quem não enxerga o :ui (o painel no :system).
 * Porquê: a mensagem de erro trazia o nome da exceção ("IOException"); ninguém sabe o que fazer com isso.
 * Para quê: tela e painel mostram um de poucos motivos em linguagem simples.
 * Como: olha a cadeia de causas (mensagem do sistema + tipo) e escolhe o motivo; o painel escreve em português
 * (a língua-fonte dele) e o i18n do navegador traduz a frase.
 */
object ErroMotivo {
    enum class Motivo { SEM_ESPACO, SEM_DESTINO, SEM_PERMISSAO, SEM_REDE, GRAVACAO, INESPERADO }

    /** O destino da cópia (pendrive, pasta, conta apagada) não existe agora. Quem lança isto já sabe o motivo. */
    class SemDestino(mensagem: String) : IllegalStateException(mensagem)

    private val ESPACO = Regex("ENOSPC|EDQUOT|no space left|not enough space|disk full|quota", RegexOption.IGNORE_CASE)
    private val PERMISSAO = Regex("EACCES|EPERM|EROFS|permission denied|read-only file system|operation not permitted", RegexOption.IGNORE_CASE)
    private val SUMIU = Regex("ENOENT|ENODEV|ENXIO|ESTALE|no such file|no such device", RegexOption.IGNORE_CASE)

    fun classificar(e: Throwable): Motivo {
        val cadeia = generateSequence(e) { it.cause?.takeIf { c -> c !== it } }.take(6).toList()
        val texto = cadeia.joinToString(" | ") { it.message.orEmpty() }
        return when {
            ESPACO.containsMatchIn(texto) -> Motivo.SEM_ESPACO
            cadeia.any { it is SecurityException } || PERMISSAO.containsMatchIn(texto) -> Motivo.SEM_PERMISSAO
            cadeia.any { it is SemDestino || it is java.nio.file.NoSuchFileException } || SUMIU.containsMatchIn(texto) -> Motivo.SEM_DESTINO
            cadeia.any { it is UnknownHostException || it is SocketTimeoutException || it is SSLException || it is SocketException } -> Motivo.SEM_REDE
            cadeia.any { it is FileNotFoundException } -> Motivo.SEM_DESTINO
            cadeia.any { it is IOException } -> Motivo.GRAVACAO
            else -> Motivo.INESPERADO
        }
    }

    /** Por que um pedido de rede a outro aparelho não foi: cada caso tem uma orientação diferente para quem usa. */
    enum class Rede { ENDERECO, SEM_REDE, DEMOROU, SEGURA, NAO_ATENDEU }

    fun rede(e: Throwable): Rede {
        val cadeia = generateSequence(e) { it.cause?.takeIf { c -> c !== it } }.take(6).toList()
        return when {
            cadeia.any { it is UnknownHostException || it is java.net.MalformedURLException } -> Rede.ENDERECO
            // O Android avisa "sem rede" só pela mensagem do sistema dentro de um ConnectException/SocketException.
            cadeia.any { it.message.orEmpty().contains("ENETUNREACH") || it.message.orEmpty().contains("Network is unreachable") } -> Rede.SEM_REDE
            cadeia.any { it is SocketTimeoutException } -> Rede.DEMOROU
            cadeia.any { it is SSLException } -> Rede.SEGURA
            else -> Rede.NAO_ATENDEU
        }
    }

    /** O motivo em português, para o painel web (as mesmas frases de erro_* em values-pt; o i18n do painel as traduz). */
    fun fraseEmPt(e: Throwable): String = when (classificar(e)) {
        Motivo.SEM_ESPACO -> "sem espaço livre"
        Motivo.SEM_DESTINO -> "o pendrive ou a pasta não está disponível"
        Motivo.SEM_PERMISSAO -> "sem permissão para gravar ali"
        Motivo.SEM_REDE -> "sem conexão"
        Motivo.GRAVACAO -> "erro ao gravar"
        Motivo.INESPERADO -> "erro inesperado"
    }
}
