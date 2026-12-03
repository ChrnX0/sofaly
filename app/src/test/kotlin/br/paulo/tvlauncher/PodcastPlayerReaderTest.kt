package br.paulo.tvlauncher

import android.content.Context
import android.content.Intent
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.listen.PodcastFeed
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowLooper

/**
 * O player de podcast com o TalkBack (caça r26, 03/12/2026): cada aviso do serviço (dois por ⏯, cada buffering, cada
 * pedaço do texto gerado) redesenha a tela, e o redesenho mandava TYPE_VIEW_FOCUSED de novo: o leitor repetia
 * "Pausar, episódio, podcast" sem tecla nenhuma. Agora o evento só sai quando a fala muda; cada passo das setas ainda
 * manda um.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
@ConscryptMode(ConscryptMode.Mode.OFF)
class PodcastPlayerReaderTest {

    @Test fun redrawsFromTheServiceDoNotRepeatTheFocusEvent() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        val app = RuntimeEnvironment.getApplication()
        val am = Shadows.shadowOf(app.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager)
        am.setEnabled(true)
        val ep = PodcastFeed.Episodio("a", "Os vulcões do Pacífico", "", 1_763_000_000_000L, 46 * 60,
            "https://exemplo.invalid/a.mp3", "audio/mpeg", 0, "", false, 0, 0, emptyList(), "")
        val e = OuvirServico.EpisodioTocando("https://exemplo.invalid/feed.xml", "Café com Ciência", "", ep)
        val i = Intent(app, PodcastPlayerActivity::class.java).putExtra("ep", e.paraJson())
        val a = Robolectric.buildActivity(PodcastPlayerActivity::class.java, i).setup().get()
        ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS)
        fun focados() = am.sentAccessibilityEvents.count { it.eventType == AccessibilityEvent.TYPE_VIEW_FOCUSED }

        // O mesmo caminho do aviso do serviço (OuvirServico.avisar -> mudou -> atualizar), três vezes sem tecla.
        val atualizar = PodcastPlayerActivity::class.java.getDeclaredMethod("atualizar").apply { isAccessible = true }
        val antes = focados()
        repeat(3) { atualizar.invoke(a); ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS) }
        assertEquals("redesenho sem tecla não fala de novo", antes, focados())

        // Um passo com a seta troca o botão: um VIEW_FOCUSED só.
        a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT))
        a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_RIGHT))
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
        assertEquals("cada passo fala uma vez", antes + 1, focados())
        a.finish()
    }
}
