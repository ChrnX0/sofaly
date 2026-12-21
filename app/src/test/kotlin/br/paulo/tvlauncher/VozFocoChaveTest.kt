package br.paulo.tvlauncher

import android.app.Activity
import android.speech.tts.TextToSpeech
import android.widget.Button
import android.widget.LinearLayout
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.input.SpokenPhraseCache
import br.paulo.tvlauncher.input.VozFoco
import br.paulo.tvlauncher.settings.Extras
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowMediaPlayer
import org.robolectric.shadows.util.DataSource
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
        // A lista de gravações é do processo e o Robolectric o reaproveita entre testes; a pasta de cache não.
        SpokenPhraseCache.esquecer()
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
     * Boot da Sala (10/12/2026, v495361): o ouvinte de foco e a cruz da HOME pediram a mesma frase em 0,34 s e a gravação
     * tocou duas vezes. A mesma frase pedida de novo logo em seguida fala uma vez só; depois de um tempo, fala de novo.
     */
    /**
     * A cruz da HOME agora avisa a voz sem esperar um leitor de tela (boot, 11/12/2026). Com a leitura do foco
     * DESLIGADA, esse aviso não pode abrir o motor nem falar nada: quem não ligou a chave não ouve a TV.
     */
    @Test fun semALeituraDoFocoOAvisoDaCruzNaoFala() {
        ShadowTextToSpeech.addLanguageAvailability(Locale.getDefault())
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        val antes = ShadowTextToSpeech.getLastTextToSpeechInstance()
        val a = Robolectric.buildActivity(Activity::class.java).setup().get().also { abertas += it }
        val item = Button(a).apply { text = "Rádio"; isFocusable = true }
        a.setContentView(LinearLayout(a).apply { addView(item) })
        item.requestFocus()
        Extras.definir(a, Extras.Chave.LER_FOCO, false)
        VozFoco.aoRetomar(a)
        VozFoco.anunciar(item); esperar(3_000)
        assertSame("chave desligada: nenhum motor de voz abriu", antes, ShadowTextToSpeech.getLastTextToSpeechInstance())
        assertFalse("e nenhuma gravação tocou", VozFoco.tocandoGuardada)
    }

    @Test fun mesmaFraseDuasVezesSeguidasFalaUmaVez() {
        val (_, um, _) = bootComAChaveLigada()
        esperar(500)
        val voz = abrirMotor()
        assertEquals(listOf("Rádio"), voz.spokenTextList)
        VozFoco.anunciar(um); esperar(500)   // a cruz da HOME pede a mesma frase que o foco acabou de pedir
        assertEquals("o 2º pedido igual não fala de novo", listOf("Rádio"), voz.spokenTextList)
        esperar(2_000)
        VozFoco.anunciar(um); esperar(500)
        assertEquals("passado o intervalo, a mesma frase fala de novo", listOf("Rádio", "Rádio"), voz.spokenTextList)
    }

    /**
     * Boot da Sala (14/12/2026, v501109): a 1ª frase da cruz esperava 350 ms e mais a fila da tela (3 mensagens de
     * 118-281 ms), e a 1ª fala saiu a 0,15 s do teto de 8 s. A 1ª da cruz no processo vai na frente da fila, sem espera;
     * as seguintes esperam o item parar, para andar rápido não virar enxurrada.
     */
    @Test fun primeiraFraseDaCruzNoBootNaoEspera() {
        val antes = ShadowTextToSpeech.getLastTextToSpeechInstance()
        val (_, um, dois) = bootComAChaveLigada(comFoco = false)
        um.isFocusable = true; dois.isFocusable = true
        um.requestFocus()
        VozFoco.anunciar(um)   // a cruz: o foco não sai dela, só o rótulo aparece
        esperar(0)
        assertNotSame("a 1ª frase da cruz foi pedida na hora (abre o motor)", antes, ShadowTextToSpeech.getLastTextToSpeechInstance())
        val voz = abrirMotor()
        assertEquals(listOf("Rádio"), voz.spokenTextList)
        dois.requestFocus()
        VozFoco.anunciar(dois); esperar(0)
        assertEquals("a 2ª espera o item parar", listOf("Rádio"), voz.spokenTextList)
        esperar(500)
        assertEquals(listOf("Rádio", "Podcasts"), voz.spokenTextList)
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
        // A gravação é pedida na fila de fundo (abrir o arquivo é disco): espera até 5 s.
        val limite = System.currentTimeMillis() + 5_000
        while (voz.lastSynthesizeToFileText == null && System.currentTimeMillis() < limite) Thread.sleep(20)
        assertEquals("com fala na fila não aquece: só grava a frase dita", "Podcasts", voz.lastSynthesizeToFileText)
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

    /**
     * 1ª fala no boot (10/12/2026): o motor do Google levava ~30 s para carregar a voz (Sala: fala em +38,7 s do nosso
     * processo). A frase dita uma vez fica gravada; no boot seguinte, com o motor ainda abrindo, a gravação toca na hora
     * e a mesma frase não é repetida quando o motor abre.
     */
    @Test fun fraseJaDitaTocaGravadaNoBootSemEsperarOMotor() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val (_, _, dois) = bootComAChaveLigada()
        dois.requestFocus(); esperar(500)
        // O motor do Robolectric só avisa o fim da gravação (onDone) quando o teste pede.
        shadowOf(ShadowTextToSpeech.getLastTextToSpeechInstance()).simulateSynthesizeToFileResult(TextToSpeech.SUCCESS)
        val voz = abrirMotor()
        assertEquals("Podcasts", voz.lastSpokenText)
        // A gravação roda na fila de fundo: espera ela terminar (até 5 s).
        val chave = SpokenPhraseCache.keyFor(app, "Podcasts")
        val gravada = java.io.File(SpokenPhraseCache.dir(app), "$chave.wav")
        val limite = System.currentTimeMillis() + 5_000
        while (SpokenPhraseCache.find(app, chave) == null && System.currentTimeMillis() < limite) Thread.sleep(20)
        assertTrue("a frase dita ficou gravada", gravada.isFile)
        assertFalse(VozFoco.tocandoGuardada)
        // O MediaPlayer do Robolectric só "toca" arquivos que conhece.
        ShadowMediaPlayer.addMediaInfo(DataSource.toDataSource(gravada.path), ShadowMediaPlayer.MediaInfo())

        // "Reboot": a chave desliga e solta o motor; a próxima tela volta com o motor fechado.
        Extras.definir(app, Extras.Chave.LER_FOCO, false); esperar(10)
        abertas.forEach { it.finish() }; abertas.clear()
        // Processo novo: a lista em memória recomeça. Como na Sala (10/12/2026), a 1ª fala chega antes de a lista
        // terminar de ler a pasta: a fila fica presa até a fala ter sido pedida.
        SpokenPhraseCache.esquecer()
        val solta = java.util.concurrent.CountDownLatch(1)
        SpokenPhraseCache.fila.rodar { solta.await(5, java.util.concurrent.TimeUnit.SECONDS) }
        val (_, um2, dois2) = bootComAChaveLigada()
        um2.requestFocus(); esperar(10)
        dois2.requestFocus(); esperar(500)
        assertFalse("lista ainda lendo: nada toca ainda", VozFoco.tocandoGuardada)
        solta.countDown()
        val ate = System.currentTimeMillis() + 5_000
        while (!VozFoco.tocandoGuardada && System.currentTimeMillis() < ate) esperar(20)
        assertTrue("a lista terminou: a frase que esperava toca da gravação, sem esperar o motor", VozFoco.tocandoGuardada)
        // O motor do Robolectric não grava WAV de verdade: a reserva (MediaPlayer) toca.
        assertEquals("arquivo que não é WAV PCM toca pelo MediaPlayer", "MediaPlayer", tocador("MediaPlayer"))
        val novo = abrirMotor()
        assertNull("o motor que abre depois não repete a frase", novo.lastSpokenText)
        assertEquals("e aquece a voz", "Sofaly", novo.lastSynthesizeToFileText)

        um2.requestFocus(); esperar(500)
        assertEquals("com o motor pronto, fala pelo motor", "Rádio", novo.lastSpokenText)
        assertFalse("e a gravação para", VozFoco.tocandoGuardada)
    }

    /**
     * Boot da Sala (10/12/2026, 2º reboot): o motor respondeu (onInit) em ~6 s, antes da 1ª fala, mas o Google só
     * disse a frase ~21 s depois, carregando a voz. Com o motor aberto e a voz fria, a frase gravada toca da gravação;
     * depois que a voz esquenta (1ª síntese até o fim), tudo volta a sair pelo motor.
     */
    @Test fun motorAbertoComVozFriaTocaAGravacao() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val (_, um, dois) = bootComAChaveLigada()
        dois.requestFocus(); esperar(500)
        shadowOf(ShadowTextToSpeech.getLastTextToSpeechInstance()).simulateSynthesizeToFileResult(TextToSpeech.SUCCESS)
        abrirMotor()
        um.requestFocus(); esperar(500)
        // As duas frases ficam gravadas (a fila de fundo termina em até 5 s).
        val arquivos = listOf("Rádio", "Podcasts").map { f ->
            val chave = SpokenPhraseCache.keyFor(app, f)
            val limite = System.currentTimeMillis() + 5_000
            while (SpokenPhraseCache.find(app, chave) == null && System.currentTimeMillis() < limite) Thread.sleep(20)
            java.io.File(SpokenPhraseCache.dir(app), "$chave.wav").also { assertTrue("\"$f\" ficou gravada", it.isFile) }
        }
        // Como o Google grava (WAV PCM 16 bits, 24 kHz, mono): toca com AudioTrack, sem o MediaPlayer (lento no boot).
        arquivos.forEach { it.writeBytes(wavPcm(24000, 4800)) }

        // "Reboot" com a lista já lida. O motor novo abre e não termina nenhuma síntese: a voz está fria.
        Extras.definir(app, Extras.Chave.LER_FOCO, false); esperar(10)
        abertas.forEach { it.finish() }; abertas.clear()
        val (_, um2, dois2) = bootComAChaveLigada()
        esperar(2_500)
        val frio = abrirMotor()
        assertEquals("o motor aberto aquece a voz", "Sofaly", frio.lastSynthesizeToFileText)
        dois2.requestFocus(); esperar(500)
        assertTrue("voz fria: a frase gravada toca da gravação", VozFoco.tocandoGuardada)
        assertNull("e não entra na fila do motor frio", frio.lastSpokenText)
        assertEquals("WAV PCM toca pelo AudioTrack", "AudioTrack", tocador("AudioTrack"))

        // A voz esquentou (o aquecimento terminou): a frase seguinte sai pelo motor e a gravação para.
        frio.utteranceProgressListener.onDone("aquecer")
        um2.requestFocus(); esperar(500)
        assertEquals("voz quente: fala pelo motor", "Rádio", frio.lastSpokenText)
        assertFalse("e a gravação para", VozFoco.tocandoGuardada)
    }

    /**
     * Boot da Sala (11/12/2026, v496088, 2 reboots): a frase da cruz da HOME mudava a cada boot ("aberto há X min"), nunca
     * batia com a gravação e o som esperava a voz do Google (~35-45 s). A cruz manda também uma frase curta e estável
     * (mundo + item): com a voz quente as duas ficam gravadas; no boot, sem gravação da frase inteira, toca a da curta,
     * mesmo quando o foco da tela já pediu a frase inteira (sem a curta) um instante antes.
     */
    @Test fun fraseDaCruzQueMudaTocaACurtaGravadaNoBoot() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val curta = "Ouvir. Rádio"
        val (_, um, _) = bootComAChaveLigada()
        esperar(2_500)
        shadowOf(ShadowTextToSpeech.getLastTextToSpeechInstance()).simulateSynthesizeToFileResult(TextToSpeech.SUCCESS)
        val voz = abrirMotor()
        voz.utteranceProgressListener.onDone("aquecer")   // voz quente: fala pelo motor
        um.text = "Rádio. aberto há 3 min"
        VozFoco.anunciar(um, curta); esperar(500)
        assertEquals("voz quente: a cruz fala a frase inteira", "Rádio. aberto há 3 min", voz.lastSpokenText)
        val chave = SpokenPhraseCache.keyFor(app, curta)
        val limite = System.currentTimeMillis() + 5_000
        while (SpokenPhraseCache.find(app, chave) == null && System.currentTimeMillis() < limite) Thread.sleep(20)
        val gravada = java.io.File(SpokenPhraseCache.dir(app), "$chave.wav")
        assertTrue("a curta também ficou gravada", gravada.isFile)
        gravada.writeBytes(wavPcm(24000, 4800))

        // "Reboot": o tempo passou, a frase inteira mudou; o motor ainda está abrindo.
        Extras.definir(app, Extras.Chave.LER_FOCO, false); esperar(10)
        abertas.forEach { it.finish() }; abertas.clear()
        val (_, um2, dois2) = bootComAChaveLigada()
        um2.text = "Rádio. aberto há 9 min"
        dois2.requestFocus(); esperar(10)
        um2.requestFocus(); esperar(500)   // o foco da tela pede a frase inteira, sem a curta: não tem gravação
        assertFalse("sem a curta, a frase nova espera o motor", VozFoco.tocandoGuardada)
        VozFoco.anunciar(um2, curta); esperar(500)
        val ate = System.currentTimeMillis() + 5_000
        while (!VozFoco.tocandoGuardada && System.currentTimeMillis() < ate) esperar(20)
        assertTrue("a cruz traz a curta: toca a gravação dela, sem esperar o motor", VozFoco.tocandoGuardada)
        assertEquals("AudioTrack", tocador("AudioTrack"))
        val novo = abrirMotor()
        assertNull("o motor que abre depois não repete o item", novo.lastSpokenText)
    }

    /** O tocador abre na fila de fundo, depois do pedido: espera até 5 s por [esperado] (o object guarda o do teste anterior). */
    private fun tocador(esperado: String): String? {
        val ate = System.currentTimeMillis() + 5_000
        while (VozFoco.tocadorDaUltimaGravacao != esperado && System.currentTimeMillis() < ate) esperar(20)
        return VozFoco.tocadorDaUltimaGravacao
    }

    /** WAV PCM 16 bits mono com [amostras] de silêncio, como o synthesizeToFile do Google grava. */
    private fun wavPcm(rate: Int, amostras: Int): ByteArray {
        val dados = amostras * 2
        val b = java.nio.ByteBuffer.allocate(44 + dados).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + dados).put("WAVE".toByteArray())
        b.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
        b.put("data".toByteArray()).putInt(dados)
        return b.array()
    }

    /**
     * No boot o serviço do Google TTS pode ainda não aceitar a ligação e o motor responde com erro. Antes o motor morto
     * ficava guardado, nenhum outro abria e a leitura ficava muda até desligar a chave; agora abre outro e a frase que
     * esperava é dita nele (15/12/2026).
     */
    @Test fun motorQueNaoAbreTentaDeNovoEFalaAFraseQueEsperava() {
        val (_, _, dois) = bootComAChaveLigada()
        dois.requestFocus(); esperar(500)
        val falhou = ShadowTextToSpeech.getLastTextToSpeechInstance()
        assertNotNull(falhou)
        shadowOf(falhou).onInitListener.onInit(TextToSpeech.ERROR)
        esperar(2_100)
        val novo = ShadowTextToSpeech.getLastTextToSpeechInstance()
        assertNotSame("abriu outro motor depois do erro", falhou, novo)
        assertEquals("a frase que esperava é dita no motor novo", "Podcasts", abrirMotor().lastSpokenText)
    }

    /** Tentativas limitadas: um motor que nunca abre não vira laço. */
    @Test fun motorQueNuncaAbreParaDeTentar() {
        val (_, _, dois) = bootComAChaveLigada()
        dois.requestFocus(); esperar(500)
        val abertos = HashSet<TextToSpeech>()
        repeat(8) {
            val t = ShadowTextToSpeech.getLastTextToSpeechInstance()
            if (abertos.add(t)) shadowOf(t).onInitListener.onInit(TextToSpeech.ERROR)
            esperar(2_100)
        }
        assertEquals("5 tentativas e para", 5, abertos.size)
    }

    /** Leva o motor a desistir: 5 aberturas com erro seguidas. Devolve quantos motores foram abertos. */
    private fun desistirDoMotor(): Int {
        val abertos = HashSet<TextToSpeech>()
        repeat(7) {
            val t = ShadowTextToSpeech.getLastTextToSpeechInstance()
            if (abertos.add(t)) shadowOf(t).onInitListener.onInit(TextToSpeech.ERROR)
            esperar(2_100)
        }
        return abertos.size
    }

    /**
     * Depois da 5ª falha a voz não fica muda até religar a leitura: o próximo pedido de fala abre o motor de novo, e o
     * motivo da falha fica registrado (15/12/2026).
     */
    @Test fun depoisDeDesistirOProximoFocoAbreOMotorDeNovo() {
        val (_, um, dois) = bootComAChaveLigada()
        dois.requestFocus(); esperar(500)
        assertEquals(5, desistirDoMotor())
        assertNotNull("o motivo da falha fica registrado", VozFoco.motivoUltimaFalha)
        val desistiu = ShadowTextToSpeech.getLastTextToSpeechInstance()
        um.requestFocus(); esperar(500)
        assertNotSame("o próximo foco abre outro motor", desistiu, ShadowTextToSpeech.getLastTextToSpeechInstance())
        assertEquals("e fala o que pediu", "Rádio", abrirMotor().lastSpokenText)
        assertNull("motor aberto limpa o motivo", VozFoco.motivoUltimaFalha)
    }

    /** Depois de desistir, a tela acender (TV saindo do descanso) abre o motor de novo, sem esperar uma fala. */
    @Test fun depoisDeDesistirATelaAcenderAbreOMotorDeNovo() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val (_, _, dois) = bootComAChaveLigada()
        dois.requestFocus(); esperar(500)
        assertEquals(5, desistirDoMotor())
        val desistiu = ShadowTextToSpeech.getLastTextToSpeechInstance()
        app.sendBroadcast(android.content.Intent(android.content.Intent.ACTION_SCREEN_ON)); esperar(100)
        assertNotSame("tela acesa abre outro motor", desistiu, ShadowTextToSpeech.getLastTextToSpeechInstance())
    }

    /** Depois de desistir, o app de voz ser atualizado (ou instalado) abre o motor de novo. */
    @Test fun depoisDeDesistirOMotorAtualizadoAbreDeNovo() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val (_, _, dois) = bootComAChaveLigada()
        dois.requestFocus(); esperar(500)
        assertEquals(5, desistirDoMotor())
        val desistiu = ShadowTextToSpeech.getLastTextToSpeechInstance()
        app.sendBroadcast(android.content.Intent(android.content.Intent.ACTION_PACKAGE_REPLACED,
            android.net.Uri.parse("package:com.google.android.tts"))); esperar(100)
        assertNotSame("motor atualizado abre outro motor", desistiu, ShadowTextToSpeech.getLastTextToSpeechInstance())
        // Uma fila de atualizações não vira laço: outra instalação logo depois não abre mais um motor.
        val reaberto = ShadowTextToSpeech.getLastTextToSpeechInstance()
        shadowOf(reaberto).onInitListener.onInit(TextToSpeech.ERROR); esperar(100)
        val depois = ShadowTextToSpeech.getLastTextToSpeechInstance()
        app.sendBroadcast(android.content.Intent(android.content.Intent.ACTION_PACKAGE_ADDED,
            android.net.Uri.parse("package:com.exemplo.outro"))); esperar(100)
        assertSame("no máximo 1 volta por minuto por instalação", depois, ShadowTextToSpeech.getLastTextToSpeechInstance())
    }

    /** A volta só existe com a leitura ligada: com a chave desligada, tela acesa não abre motor nenhum. */
    @Test fun comALeituraDesligadaATelaAcesaNaoAbreMotor() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val (_, _, dois) = bootComAChaveLigada()
        dois.requestFocus(); esperar(500)
        desistirDoMotor()
        Extras.definir(app, Extras.Chave.LER_FOCO, false); esperar(10)
        val antes = ShadowTextToSpeech.getLastTextToSpeechInstance()
        app.sendBroadcast(android.content.Intent(android.content.Intent.ACTION_SCREEN_ON)); esperar(2_500)
        assertSame(antes, ShadowTextToSpeech.getLastTextToSpeechInstance())
    }

    /**
     * A gravação que a lista conhece sumiu do disco (o sistema limpa o cache quando falta espaço): antes a frase se
     * perdia em silêncio, porque já tinha saído da fila do motor, e a mesma frase falhava de novo a cada vez. Agora a
     * gravação sai da lista e a frase é dita pelo motor quando ele abrir (15/12/2026).
     */
    @Test fun gravacaoQueSumiuVoltaParaOMotor() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val chave = SpokenPhraseCache.keyFor(app, "Podcasts")
        val gravada = java.io.File(SpokenPhraseCache.dir(app).apply { mkdirs() }, "$chave.wav")
        gravada.writeBytes(wavPcm(24000, 4800))
        SpokenPhraseCache.esquecer()
        SpokenPhraseCache.aquecer(app)
        val limite = System.currentTimeMillis() + 5_000
        while (!SpokenPhraseCache.pronta && System.currentTimeMillis() < limite) Thread.sleep(20)
        assertNotNull("a lista conhece a gravação", SpokenPhraseCache.find(app, chave))
        assertTrue(gravada.delete())

        val (_, _, dois) = bootComAChaveLigada()
        dois.requestFocus(); esperar(500)
        val ate = System.currentTimeMillis() + 5_000
        // A fila tira a gravação da lista e depois avisa a tela, que devolve a frase ao motor.
        while ((SpokenPhraseCache.find(app, chave) != null || VozFoco.tocandoGuardada) && System.currentTimeMillis() < ate) esperar(20)
        assertNull("a gravação que sumiu saiu da lista", SpokenPhraseCache.find(app, chave))
        assertFalse(VozFoco.tocandoGuardada)
        assertEquals("e a frase é dita pelo motor", "Podcasts", abrirMotor().lastSpokenText)
    }

    /** Frase sem gravação, com o motor abrindo: espera o motor, como antes (nada toca). */
    @Test fun fraseNovaNoBootEsperaOMotor() {
        val (_, _, dois) = bootComAChaveLigada()
        dois.requestFocus(); esperar(500)
        assertFalse(VozFoco.tocandoGuardada)
        assertEquals("Podcasts", abrirMotor().lastSpokenText)
    }

    @Test fun chaveDaGravacaoMudaComVozEVelocidade() {
        val a = SpokenPhraseCache.key("Rádio", "pt-BR", "com.google.android.tts", "100", "100")
        assertEquals(a, SpokenPhraseCache.key("Rádio", "pt-BR", "com.google.android.tts", "100", "100"))
        assertNotEquals(a, SpokenPhraseCache.key("Rádio", "en-US", "com.google.android.tts", "100", "100"))
        assertNotEquals(a, SpokenPhraseCache.key("Rádio", "pt-BR", "com.google.android.tts", "150", "100"))
        assertNotEquals(a, SpokenPhraseCache.key("Podcasts", "pt-BR", "com.google.android.tts", "100", "100"))
    }

    @Test fun podaGuardaAsMaisRecentes() {
        val d = java.nio.file.Files.createTempDirectory("voz").toFile()
        for (i in 0 until 5) java.io.File(d, "$i.wav").apply { writeBytes(ByteArray(100)); setLastModified(1_000_000L + i * 1000) }
        SpokenPhraseCache.prune(d, maxFiles = 3, maxBytes = 10_000)
        assertEquals(setOf("2.wav", "3.wav", "4.wav"), d.list()!!.toSet())
        SpokenPhraseCache.prune(d, maxFiles = 10, maxBytes = 150)
        assertEquals(setOf("4.wav"), d.list()!!.toSet())
        d.deleteRecursively()
    }
}
