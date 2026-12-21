package br.paulo.tvlauncher

import android.app.Activity
import br.paulo.tvlauncher.observer.ScreenTrail
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/** A tela na frente vista de dentro do processo (#2304): a conferência de telas não depende só do evento de janela. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class ScreenTrailFocusTest {
    @Test fun emFocoSoComATelaRetomadaEFocada() {
        ScreenTrail.instalar(RuntimeEnvironment.getApplication())
        val tela = Robolectric.buildActivity(Activity::class.java).setup().visible()
        tela.windowFocusChanged(true)
        assertEquals(Activity::class.java.name, ScreenTrail.emFoco())
        tela.windowFocusChanged(false)   // diálogo por cima
        assertNull(ScreenTrail.emFoco())
        tela.windowFocusChanged(true)
        tela.pause()
        assertNull(ScreenTrail.emFoco())
    }
}
