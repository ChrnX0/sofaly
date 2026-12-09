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
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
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
    private val abertas = ArrayList<Activity>()

    @After fun desligar() {
        Extras.definir(InstrumentationRegistry.getInstrumentation().targetContext, Extras.Chave.LER_FOCO, false); esperar(10)
        // Fecha as telas do teste: o ouvinte da chave guarda a tela da frente, e uma tela viva de um teste anterior
        // falava (e abria o motor) quando o teste seguinte ligava a chave antes de abrir a própria tela.
        abertas.forEach { it.finish() }; abertas.clear()
    }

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
        val a = Robolectric.buildActivity(Activity::class.java).setup().get().also { abertas += it }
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
    /**
     * Boot com a chave já ligada: a chave está ligada ANTES de a tela voltar, e quem chama [VozFoco.aoRetomar] é o
     * LauncherApp no onResume (o Robolectric usa o app de verdade). Ligar a chave com a tela já aberta é outro caminho
     * (fala na hora, [ligarAChaveNaTelaJaAbertaFalaNaHora]).
     */
    private fun bootComAChaveLigada(comFoco: Boolean = true): Triple<Activity, Button, Button> {
        ShadowTextToSpeech.addLanguageAvailability(Locale.getDefault())
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        val c = Robolectric.buildActivity(Activity::class.java).create().start()
        val a = c.get().also { abertas += it }
        val um = Button(a).apply { text = "Rádio"; isFocusable = comFoco }
        val dois = Button(a).apply { text = "Podcasts"; isFocusable = comFoco }
        a.setContentView(LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; addView(um); addView(dois) })
        if (comFoco) um.requestFocus()
        Extras.definir(a, Extras.Chave.LER_FOCO, true)
        c.resume().visible()
        return Triple(a, um, dois)
    }

    /**
     * Boot com a chave já ligada (09/12/2026), numa tela que ainda não tem nada em foco: o motor de voz abre 2 s depois,
     * sem disputar a abertura, e aquece a voz sem som (o Google TTS carregava a voz só na 1ª fala: ~8 s de espera na
     * 1ª seta, medido na Sala). Quando a tela já volta com algo em foco, essa fala abre o motor na hora.
     */
    @Test fun bootComAChaveLigadaAbreDepoisEAqueceSemSom() {
        val antes = ShadowTextToSpeech.getLastTextToSpeechInstance()
        bootComAChaveLigada(comFoco = false)
        esperar(500)
        assertSame("na abertura da tela o motor ainda não abriu", antes, ShadowTextToSpeech.getLastTextToSpeechInstance())
        esperar(2_000)
        assertNotSame("2 s depois abre o motor", antes, ShadowTextToSpeech.getLastTextToSpeechInstance())
        val voz = abrirMotor()
        assertEquals("aquece num arquivo, sem tocar nada", "Sofaly", voz.lastSynthesizeToFileText)
        assertNull("o aquecimento não fala", voz.lastSpokenText)
    }

    /** Quem anda antes dos 2 s não espera: a 1ª fala abre o motor na hora e é dita quando ele abrir. */
    @Test fun andarAntesDaAberturaLigaNaHora() {
        val antes = ShadowTextToSpeech.getLastTextToSpeechInstance()
        val (_, _, dois) = bootComAChaveLigada()
        dois.requestFocus(); esperar(500)
        assertNotSame("a fala abriu o motor antes dos 2 s", antes, ShadowTextToSpeech.getLastTextToSpeechInstance())
        val voz = abrirMotor()
        assertEquals("Podcasts", voz.lastSpokenText)
        assertNull("com fala na fila não precisa aquecer", voz.lastSynthesizeToFileText)
    }

    /**
     * O processo do Google TTS morreu (Sala, 09/12/2026: "speak failed: not bound to TTS engine" em toda seta até
     * reiniciar o launcher). A 1ª fala que falha abre um motor novo e é dita quando ele abrir.
     */
    @Test fun motorDeVozMortoReligaNaProximaFala() {
        val (_, um, dois) = bootComAChaveLigada()
        esperar(2_100)
        val velho = ShadowTextToSpeech.getLastTextToSpeechInstance()
        abrirMotor()
        velho.shutdown()   // como o motor morto: speak devolve ERROR
        dois.requestFocus(); esperar(500)
        val novo = ShadowTextToSpeech.getLastTextToSpeechInstance()
        assertNotSame("abriu um motor novo", velho, novo)
        val voz = abrirMotor()
        assertEquals("a fala que falhou é dita no motor novo", "Podcasts", voz.lastSpokenText)
        um.requestFocus(); esperar(500)
        assertEquals("e as seguintes também", "Rádio", voz.lastSpokenText)
    }

    /**
     * Boot com a chave ligada (09/12/2026): o serviço de acessibilidade conecta antes da HOME e já abre e aquece o motor;
     * a HOME que volta depois com algo em foco usa esse motor, sem abrir outro.
     */
    @Test fun servicoConectadoAqueceAntesDaHome() {
        ShadowTextToSpeech.addLanguageAvailability(Locale.getDefault())
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        Extras.definir(app, Extras.Chave.LER_FOCO, true)
        val antes = ShadowTextToSpeech.getLastTextToSpeechInstance()
        VozFoco.aoConectarServico(app)
        val tts = ShadowTextToSpeech.getLastTextToSpeechInstance()
        assertNotSame("o serviço conectado abre o motor na hora", antes, tts)
        val voz = abrirMotor()
        assertEquals("aquece num arquivo, sem tocar nada", "Sofaly", voz.lastSynthesizeToFileText)
        assertNull("o aquecimento não fala", voz.lastSpokenText)

        val (_, _, dois) = bootComAChaveLigada()
        dois.requestFocus(); esperar(500)
        assertSame("a HOME usa o motor já aberto", tts, ShadowTextToSpeech.getLastTextToSpeechInstance())
        assertEquals("e fala na hora, com a voz já quente", "Podcasts", voz.lastSpokenText)
    }
}
