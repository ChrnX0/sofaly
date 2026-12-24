package br.paulo.tvlauncher

import android.media.AudioTrack
import br.paulo.tvlauncher.listen.SleepNoise
import br.paulo.tvlauncher.listen.SleepNoisePlayer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowAudioTrack

/** O som do Android caiu no meio do ruído (ERROR_DEAD_OBJECT): acaba e avisa, em vez de girar mudo até o timer (24/12/2026). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [SleepNoiseDeadTrackTest.DeadTrack::class])
@ConscryptMode(ConscryptMode.Mode.OFF)
class SleepNoiseDeadTrackTest {
    @Implements(AudioTrack::class)
    class DeadTrack : ShadowAudioTrack() {
        @Implementation fun write(audioData: FloatArray, offset: Int, size: Int, mode: Int): Int = AudioTrack.ERROR_DEAD_OBJECT
    }

    @Test fun faixaMortaAcabaEAvisa() {
        val acabou = CountDownLatch(1)
        val p = SleepNoisePlayer(SleepNoise.Cor.entries.first(), 0L) { acabou.countDown() }
        try {
            assertTrue(p.comecar())
            assertTrue("o ruído sem som acaba", acabou.await(5, TimeUnit.SECONDS))
            assertFalse(p.tocando)
        } finally { p.soltar() }
    }
}
