package br.paulo.tvlauncher

import android.app.Activity
import android.speech.tts.TextToSpeech
import android.widget.Button
import android.widget.LinearLayout
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.input.VozFoco
import br.paulo.tvlauncher.settings.Extras
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowTextToSpeech
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Item 266 da Revisão (04/12/2026): "Ler em voz alta o que está em foco" só começava a falar depois de sair e voltar à
 * tela. O ouvinte de foco só era posto ao retomar uma tela, e quem liga a chave está numa tela já retomada (as
 * Configurações). Agora a chave faz efeito na hora: a própria linha em foco é dita e a próxima seta também.
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34])
class VozFocoChaveTest {
    @After fun desligar() { Extras.definir(InstrumentationRegistry.getInstrumentation().targetContext, Extras.Chave.LER_FOCO, false); esperar(10) }

    private fun esperar(ms: Long) = ShadowLooper.idleMainLooper(ms, TimeUnit.MILLISECONDS)

    /** O motor de voz da TV abre de forma assíncrona; aqui ele abre quando o teste manda. */
    private fun abrirMotor(): ShadowTextToSpeech {
        val tts = ShadowTextToSpeech.getLastTextToSpeechInstance()
        assertNotNull("ligar a chave nesta tela não ligou o motor de voz", tts)
        val s = shadowOf(tts)
        s.onInitListener.onInit(TextToSpeech.SUCCESS)
        return s
    }

    @Test fun ligarAChaveNaTelaJaAbertaFalaNaHora() {
        ShadowTextToSpeech.addLanguageAvailability(Locale.getDefault())
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        val linha = Button(a).apply { text = "Ler em voz alta o que está em foco"; isFocusable = true }
        val outra = Button(a).apply { text = "Som ao navegar"; isFocusable = true }
        a.setContentView(LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; addView(linha); addView(outra) })
        linha.requestFocus()
        VozFoco.aoRetomar(a)   // o LauncherApp faz isto ao retomar; a chave ainda está desligada

        Extras.definir(a, Extras.Chave.LER_FOCO, true)   // OK na linha da chave, sem sair da tela
        esperar(50)
        val voz = abrirMotor()
        assertEquals("ao ligar, diz o item em foco", "Ler em voz alta o que está em foco", voz.lastSpokenText)

        outra.requestFocus(); esperar(500)
        assertEquals("a seta seguinte, na mesma tela, já fala", "Som ao navegar", voz.lastSpokenText)

        Extras.definir(a, Extras.Chave.LER_FOCO, false); esperar(50)
        assertEquals("desligar solta o motor de voz na hora", true, voz.isShutdown)
    }
}
