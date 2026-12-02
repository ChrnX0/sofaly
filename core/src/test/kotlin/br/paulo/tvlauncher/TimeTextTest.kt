package br.paulo.tvlauncher

import java.util.Locale
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Test

/** TimeText: as horas em texto que cada tela formatava à mão ("HH:mm" e "%02d:%02d") até a limpeza de 02/12/2026. */
class TimeTextTest {
    @Test fun minutoDoDiaEHoraEMinuto() {
        assertEquals("00:00", TimeText.minuteOfDay(0))
        assertEquals("03:30", TimeText.minuteOfDay(210))
        assertEquals("23:59", TimeText.minuteOfDay(23 * 60 + 59))
        assertEquals("07:05", TimeText.hourMinute(7, 5))
    }

    @Test fun relogioNoFusoDaTv() {
        val antes = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("America/Sao_Paulo"))
            assertEquals("21:30", TimeText.clock(1_796_171_400_000L))   // 02/12/2026 00:30 UTC = 21:30 do dia 1 em São Paulo
        } finally {
            TimeZone.setDefault(antes)
        }
    }

    // 12/24 h (caça 02/12/2026): todas as horas seguem o padrão ligado ao ClockStyle.
    @Test fun dozeHorasComAmPm() {
        assertEquals("7:05 AM", TimeText.hourMinute(7, 5, "h:mm a", Locale.US))
        assertEquals("12:00 PM", TimeText.hourMinute(12, 0, "h:mm a", Locale.US))
        assertEquals("11:59 PM", TimeText.hourMinute(23, 59, "h:mm a", Locale.US))
        assertEquals("12:00 AM", TimeText.hourMinute(0, 0, "h:mm a", Locale.US))
    }

    @Test fun seguePadraoLigadoEVoltaAo24hSeFalhar() {
        val antes = TimeText.patternSource
        val local = Locale.getDefault()
        try {
            Locale.setDefault(Locale.US)
            TimeText.patternSource = { "h:mm a" }
            assertEquals("3:40 PM", TimeText.minuteOfDay(15 * 60 + 40))
            TimeText.patternSource = { throw IllegalStateException("prefs fora") }
            assertEquals("15:40", TimeText.minuteOfDay(15 * 60 + 40))
            TimeText.patternSource = { "" }
            assertEquals("15:40", TimeText.minuteOfDay(15 * 60 + 40))
        } finally {
            TimeText.patternSource = antes; Locale.setDefault(local)
        }
    }

    @Test fun versao24hParaJsonNaoMuda() {
        val antes = TimeText.patternSource
        try {
            TimeText.patternSource = { "h:mm a" }
            assertEquals("07:05", TimeText.minuteOfDay24(7 * 60 + 5))
        } finally {
            TimeText.patternSource = antes
        }
    }
}
