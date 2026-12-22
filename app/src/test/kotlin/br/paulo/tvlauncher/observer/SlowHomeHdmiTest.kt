package br.paulo.tvlauncher.observer

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import br.paulo.tvlauncher.CodeSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.ConscryptMode

/** #714 (21/12/2026): o SLOW_HOME anota se havia sinal na ponta do HDMI. */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
class SlowHomeHdmiTest {
    private val app: Context get() = RuntimeEnvironment.getApplication()

    @Suppress("DEPRECATION")
    private fun aviso(estado: Int) = app.sendStickyBroadcast(
        Intent(AudioManager.ACTION_HDMI_AUDIO_PLUG).putExtra(AudioManager.EXTRA_AUDIO_PLUG_STATE, estado))

    @Test fun leOUltimoAvisoDoHdmi() {
        assertNull("sem aviso não inventa resposta", ObserverTv.hdmiOn(app))
        aviso(1)
        assertEquals(true, ObserverTv.hdmiOn(app))
        aviso(0)
        assertEquals(false, ObserverTv.hdmiOn(app))
    }

    @Test fun vaiNoContextoDoSlowHome() {
        assertTrue(".put(\"hdmi_on\", hdmiOn(ctx)" in CodeSource.file("ObserverTv.kt").readText())
    }
}
