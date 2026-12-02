package br.paulo.tvlauncher

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Horas em texto num lugar só (limpeza da refatoração G, 02/12/2026: cada tela tinha a sua cópia de "HH:mm" e de
 * "%02d:%02d"). Idioma e fuso da TV, como as cópias faziam. JSON e protocolos que pedem Locale.ROOT continuam com a sua;
 * listas que desenham centenas de horários guardam um SimpleDateFormat próprio (criar um por linha custa) feito com
 * [pattern].
 *
 * 12/24 h (caça 02/12/2026): só a hora da barra seguia o formato escolhido (ClockStyle); guia, alarmes, gravações e
 * lembretes ficavam sempre em 24 h, e num Android em 12 h a barra dizia "3:40" e o guia "15:40". Agora todas passam
 * por [pattern], que o LauncherApp liga ao ClockStyle.shortPattern.
 */
object TimeText {
    const val H24 = "HH:mm"

    /** Padrão curto (sem segundos) que a TV usa agora; "HH:mm" até o app ligar o ClockStyle, e nos testes JVM. */
    @Volatile var patternSource: () -> String = { H24 }

    fun pattern(): String = runCatching { patternSource() }.getOrNull()?.takeIf { it.isNotBlank() } ?: H24

    /** "21:30" (ou "9:30 PM" com a TV em 12 h) para um instante (ms desde 1970). */
    fun clock(ms: Long): String = SimpleDateFormat(pattern(), Locale.getDefault()).format(Date(ms))

    /** "07:05" (ou "7:05 AM") para hora e minuto. */
    fun hourMinute(hour: Int, minute: Int): String = hourMinute(hour, minute, pattern())

    /** Puro: [hour]:[minute] no [padrao], sem depender do fuso nem do dia (horário de verão não pula a hora). */
    fun hourMinute(hour: Int, minute: Int, padrao: String, local: Locale = Locale.getDefault()): String =
        SimpleDateFormat(padrao, local).apply { timeZone = TimeZone.getTimeZone("UTC") }
            .format(Date(((hour.coerceIn(0, 23) * 60L) + minute.coerceIn(0, 59)) * 60_000L))

    /** "07:05" (ou "7:05 AM") para um minuto do dia (0 a 1439). */
    fun minuteOfDay(minute: Int): String = hourMinute(minute / 60, minute % 60)

    /** "07:05" sempre em 24 h e com algarismos latinos: para JSON e registros que outro programa lê. */
    fun minuteOfDay24(minute: Int): String = "%02d:%02d".format(Locale.ROOT, minute / 60, minute % 60)

    /** "21:30" sempre em 24 h e com algarismos latinos, para JSON. */
    fun clock24(ms: Long): String = SimpleDateFormat(H24, Locale.ROOT).format(Date(ms))
}
