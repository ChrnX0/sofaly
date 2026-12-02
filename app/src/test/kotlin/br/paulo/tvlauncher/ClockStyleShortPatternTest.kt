package br.paulo.tvlauncher

import br.paulo.tvlauncher.settings.ClockStyle
import br.paulo.tvlauncher.settings.ClockStyle.Format
import org.junit.Assert.assertEquals
import org.junit.Test

/** A hora fora da barra (caça 02/12/2026): segue o 12/24 h do relógio, sem segundos, e em 12 h sempre com AM/PM. */
class ClockStyleShortPatternTest {
    @Test fun automaticoSegueOAndroid() {
        assertEquals("HH:mm", ClockStyle.shortPattern(Format.AUTO, sistema24 = true))
        assertEquals("h:mm a", ClockStyle.shortPattern(Format.AUTO, sistema24 = false))
    }

    @Test fun escolhaDoDonoVenceOAndroid() {
        assertEquals("HH:mm", ClockStyle.shortPattern(Format.H24, sistema24 = false))
        assertEquals("h:mm a", ClockStyle.shortPattern(Format.H12, sistema24 = true))
        assertEquals("h:mm a", ClockStyle.shortPattern(Format.H12_AMPM, sistema24 = true))
    }

    @Test fun segundosSoNaBarra() {
        assertEquals("HH:mm", ClockStyle.shortPattern(Format.SECONDS, sistema24 = true))
        assertEquals("h:mm a", ClockStyle.shortPattern(Format.SECONDS, sistema24 = false))
    }
}
