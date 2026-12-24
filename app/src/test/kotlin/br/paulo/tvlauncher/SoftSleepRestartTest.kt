package br.paulo.tvlauncher

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.media.AudioManager
import android.view.accessibility.AccessibilityEvent
import br.paulo.tvlauncher.alarm.SonoSuave
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowLooper

/**
 * Trocar o tempo do timer de sono com o volume já descendo (depuração de 24/12/2026): a descida nova lia o volume baixo como
 * se fosse o de antes, e no fim a TV ficava com ele baixo.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class SoftSleepRestartTest {
    class Servico : AccessibilityService() {
        override fun onAccessibilityEvent(e: AccessibilityEvent?) {}
        override fun onInterrupt() {}
    }

    private val ctx get() = RuntimeEnvironment.getApplication()
    private val audio get() = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val volume get() = audio.getStreamVolume(AudioManager.STREAM_MUSIC)

    @After fun limpa() { SonoSuave.parar(ctx); ShadowLooper.idleMainLooper(); TvAccessibility.source = null }

    @Test fun recomecarNaoPerdeOVolumeDeAntes() {
        val s = Robolectric.buildService(Servico::class.java).create().get()
        TvAccessibility.source = { s }
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, 10, 0)
        SonoSuave.comecar(ctx, System.currentTimeMillis() - 1)   // fim já passou: desce tudo de uma vez
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
        assertTrue("desceu: $volume", volume < 10)
        // Como o Desligamento.agendar: cancela o de antes e começa o novo, na mesma volta da fila.
        SonoSuave.parar(ctx); SonoSuave.comecar(ctx, System.currentTimeMillis() - 1)
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
        SonoSuave.parar(ctx)
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
        assertEquals(10, volume)
    }
}
