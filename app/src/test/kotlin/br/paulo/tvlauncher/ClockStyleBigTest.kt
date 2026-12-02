package br.paulo.tvlauncher

import br.paulo.tvlauncher.settings.ClockStyle
import br.paulo.tvlauncher.settings.ClockStyle.Format
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A hora grande do descanso e do esmaecer (caça 02/12/2026) segue o 12/24 h escolhido em Aparência, não só o Android. */
class ClockStyleBigTest {
    @Test fun escolhaDoDonoVenceOAndroid() {
        assertTrue(ClockStyle.uses24(Format.H24, sistema24 = false))
        assertFalse(ClockStyle.uses24(Format.H12, sistema24 = true))
        assertFalse(ClockStyle.uses24(Format.H12_AMPM, sistema24 = true))
    }

    @Test fun automaticoESegundosSeguemOAndroid() {
        assertTrue(ClockStyle.uses24(Format.AUTO, sistema24 = true))
        assertFalse(ClockStyle.uses24(Format.AUTO, sistema24 = false))
        assertTrue(ClockStyle.uses24(Format.SECONDS, sistema24 = true))
        assertFalse(ClockStyle.uses24(Format.SECONDS, sistema24 = false))
    }
}
