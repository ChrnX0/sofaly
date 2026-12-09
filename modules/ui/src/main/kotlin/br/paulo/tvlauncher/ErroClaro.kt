package br.paulo.tvlauncher

import android.content.Context
import br.paulo.tvlauncher.resources.R
import java.io.FileNotFoundException
import java.io.IOException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * Motivo em linguagem simples para mostrar na tela no lugar do nome da exceção ("IOException", "FileNotFoundException").
 * Porquê: a tela do backup noturno mostrava "não consegui gravar na TV (IOException)" — ninguém sabe o que fazer com isso.
 * Para quê: quem olha a tela entende se falta espaço, se o pendrive saiu, se faltou permissão ou rede.
 * Como: olha a cadeia de causas (mensagem do sistema + tipo) e escolhe um de poucos motivos, cada um com texto nas línguas
 * do app. O detalhe técnico continua no Log e no Diagnóstico (RegistroErros), nunca na tela.
 */
object ErroClaro {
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

    private fun recurso(m: Motivo) = when (m) {
        Motivo.SEM_ESPACO -> R.string.erro_sem_espaco
        Motivo.SEM_DESTINO -> R.string.erro_sem_destino
        Motivo.SEM_PERMISSAO -> R.string.erro_sem_permissao
        Motivo.SEM_REDE -> R.string.erro_sem_rede
        Motivo.GRAVACAO -> R.string.erro_gravacao
        Motivo.INESPERADO -> R.string.erro_inesperado
    }

    /** O motivo, no idioma do app. */
    fun texto(ctx: Context, e: Throwable): String = ctx.getString(recurso(classificar(e)))
}
