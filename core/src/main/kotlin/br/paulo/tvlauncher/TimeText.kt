package br.paulo.tvlauncher

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Horas em texto num lugar só (limpeza da refatoração G, 02/12/2026: cada tela tinha a sua cópia de "HH:mm" e de
 * "%02d:%02d"). Idioma e fuso da TV, como as cópias faziam. JSON e protocolos que pedem Locale.ROOT continuam com a sua;
 * listas que desenham centenas de horários guardam um SimpleDateFormat próprio (criar um por linha custa).
 */
object TimeText {
    /** "21:30" para um instante (ms desde 1970). */
    fun clock(ms: Long): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ms))

    /** "07:05" para hora e minuto. */
    fun hourMinute(hour: Int, minute: Int): String = "%02d:%02d".format(hour, minute)

    /** "07:05" para um minuto do dia (0 a 1439). */
    fun minuteOfDay(minute: Int): String = hourMinute(minute / 60, minute % 60)
}
