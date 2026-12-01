package br.paulo.tvlauncher

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Data do HTTP (RFC 1123), sempre em GMT e em inglês: "Sat, 14 Nov 2026 19:50:29 GMT". Enxugamento da G (01/12/2026):
 * o WebDAV (DavLogica) e o relógio das falhas (Falhas) tinham cada um o seu leitor.
 */
object HttpDate {
    /** Milissegundos -> texto (Last-Modified, getlastmodified). */
    fun format(ms: Long): String = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss 'GMT'", Locale.US)
        .apply { timeZone = TimeZone.getTimeZone("GMT") }.format(Date(ms))

    /** Texto -> milissegundos, ou null se vazio ou fora do formato. Estrito (sem "lenient"). */
    fun parse(text: String?): Long? {
        val t = text?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return try {
            SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US)
                .apply { timeZone = TimeZone.getTimeZone("GMT"); isLenient = false }.parse(t)?.time
        } catch (e: java.text.ParseException) { null }
    }
}
