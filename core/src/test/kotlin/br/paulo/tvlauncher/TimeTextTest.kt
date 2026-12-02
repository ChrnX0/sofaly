package br.paulo.tvlauncher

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
}
