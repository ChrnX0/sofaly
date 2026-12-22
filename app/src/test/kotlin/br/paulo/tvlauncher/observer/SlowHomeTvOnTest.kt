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

/** #714 (21/12/2026): o SLOW_HOME anota se a TV do outro lado do HDMI estava ligada. */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
class SlowHomeTvOnTest {
    private val app: Context get() = RuntimeEnvironment.getApplication()

    @Suppress("DEPRECATION")
    private fun aviso(estado: Int) = app.sendStickyBroadcast(
        Intent(AudioManager.ACTION_HDMI_AUDIO_PLUG).putExtra(AudioManager.EXTRA_AUDIO_PLUG_STATE, estado))

    @Test fun leOUltimoAvisoDoHdmi() {
        assertNull("sem aviso não inventa resposta", ObserverTv.tvOn(app))
        aviso(1)
        assertEquals(true, ObserverTv.tvOn(app))
        aviso(0)
        assertEquals(false, ObserverTv.tvOn(app))
    }

    @Test fun vaiNoContextoDoSlowHome() {
        assertTrue(".put(\"tv_on\", tvOn(ctx)" in CodeSource.file("ObserverTv.kt").readText())
    }
}
