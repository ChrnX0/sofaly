package br.paulo.tvlauncher.input

import br.paulo.tvlauncher.safeSummary
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaPlayer
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.TextView
import br.paulo.tvlauncher.ClockAge
import br.paulo.tvlauncher.TvScreens
import br.paulo.tvlauncher.home.SonsCruz
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.settings.Extras
import java.io.File
import java.lang.ref.WeakReference
import java.util.Locale

/**
 * Ideia 48 (14/11/2026): com a chave LER_FOCO ligada, toda tela do launcher fala o que ganhou o foco. Um ponto só,
 * sem tocar em cada tela: o `LauncherApp` chama [aoRetomar] em cada Activity, que ganha um ouvinte global de foco.
 *
 * Antes só o modo simples falava o card em foco; ele continua com a voz dele (a tela dele fica de fora daqui, para
 * não falar duas vezes). Fala depois de [ESPERA_MS] parado no item: descer uma lista rápido não vira uma enxurrada.
 * O motor de voz (o do Google, já na TV) só liga com a chave ligada e é solto quando ela desliga.
 */
object VozFoco {
    // Só marcos de tempo (abrir, responder), nunca o texto falado: medir a 1ª fala no boot pelo logcat.
    private const val TAG = "TvLauncher.Voz"
    private const val ESPERA_MS = 350L
    // Abrir o motor de voz espera a tela abrir (no boot é a HOME): o Google TTS sobe um processo e carrega a voz por
    // ~8 s num núcleo (Sala, 09/12/2026). Se alguém andar antes disso, a 1ª fala liga o motor na hora (ver [falar]).
    private const val ABRIR_DEPOIS_MS = 2_000L
    // Religar o motor morto no máximo uma vez nesse intervalo: speak também dá ERROR por outros motivos e não pode virar laço.
    private const val RELIGAR_INTERVALO_MS = 10_000L
    // A mesma frase pedida de novo dentro disto não fala outra vez. Boot da Sala (10/12/2026, v495361): a gravação tocou
    // duas vezes em 0,34 s, porque dois caminhos (o ouvinte de foco e a cruz da HOME) pediram a mesma frase com a thread
    // da tela ocupada, e a 2ª parava a 1ª e recomeçava. Andar para outro item e voltar muda a frase no meio: fala de novo.
    private const val REPETIDA_MS = 1_500L
    // Vazamento corrigido (20/11/2026): antes era um WeakHashMap<tela, ouvinte>, mas o ouvinte (o valor) segura a
    // própria tela (a chave), e aí o mapa nunca soltava nenhuma: cada tela aberta com a leitura ligada ficava presa na
    // memória para sempre. Agora o ouvinte mora na própria tela (uma etiqueta da view) e aqui só fica uma referência
    // fraca, que não impede o Android de jogar a tela fechada fora.
    private val telas = ArrayList<WeakReference<View>>()
    private var voz: TextToSpeech? = null
    private var pronta = false
    // O motor já disse ou sintetizou algo até o fim: a voz do idioma está carregada. No boot da Sala (10/12/2026) o
    // onInit chegou em ~6 s, mas a 1ª fala só saiu ~21 s depois (o Google carrega a voz na 1ª síntese); enquanto a voz
    // está fria, a frase que tem gravação toca dela, como com o motor fechado. Escrita na thread do motor.
    @Volatile private var aquecida = false
    // O aquecimento sem som já foi pedido a este motor (um por motor: falas seguidas não enfileiram outro).
    private var aquecerPedido = false
    // Fraca também: a fala pendente segura a tela (e a Activity) até rodar.
    private var pendente: WeakReference<Runnable>? = null

    // A tela da frente, para a chave fazer efeito na hora (item 266 da Revisão, 04/12/2026): o ouvinte só era posto ao
    // voltar a uma tela, então ligar a leitura nas Configurações deixava a própria tela muda até sair e voltar.
    private var atual: WeakReference<Activity>? = null
    // Forte de propósito: o SharedPreferences guarda os ouvintes num mapa fraco e soltaria este. Só o contexto do app.
    private var ouvinteChave: android.content.SharedPreferences.OnSharedPreferenceChangeListener? = null
    private var ouvinteApp: WeakReference<android.content.Context>? = null   // um app por processo; nos testes, um por teste
    // Frase pedida antes de o motor de voz ficar pronto (a 1ª, logo depois de ligar a chave): fala assim que ele abre.
    private var naFila: String? = null
    // A frase curta e estável do mesmo pedido (só a cruz da HOME manda, ver [anunciar]): reserva para tocar da gravação.
    private var naFilaCurta: String? = null
    // Contexto do app (não segura tela nenhuma), para ligar ou religar o motor fora de uma Activity.
    private var app: Context? = null
    private var abrirAgendado: Runnable? = null
    private var abrirNo: Handler? = null
    private var ultimaReligada = 0L
    // Aberturas seguidas do motor que responderam com erro (no boot o serviço do Google TTS pode ainda não aceitar a
    // ligação). Até [ABRIR_TENTATIVAS] tentativas, uma a cada [ABRIR_DEPOIS_MS]; zera quando um motor abre.
    private var falhasAbrir = 0
    private const val ABRIR_TENTATIVAS = 5
    // Depois das tentativas a fala não fica muda à espera de alguém religar a chave: o próximo pedido de fala abre o
    // motor de novo ([falar]), e também a tela acender e o app do motor ser instalado ou atualizado ([ouvirVolta]).
    private var ouvinteVolta: BroadcastReceiver? = null
    private var voltaPorPacoteEm = 0L
    /** Para os testes e o log: por que o motor não abriu da última vez (null = abriu ou nunca falhou). */
    @Volatile var motivoUltimaFalha: String? = null
        private set
    // A última frase pedida por quem usa (foco, cruz, chave) e quando: ver [REPETIDA_MS].
    private var ultimaFrase: String? = null
    private var ultimaFraseEm = 0L
    // Gravação de uma frase já dita, tocando enquanto o motor de voz abre (boot): ver [SpokenPhraseCache].
    private var clipe: Clipe? = null
    // Cada pedido de tocar ganha um número; parar ou pedir outra frase invalida o que ainda está abrindo na fila.
    @Volatile private var geracao = 0
    private var clipePedido = false
    private const val GUARDAR = "guardar:"
    private const val FALA = "foco"

    /** Para os testes: uma frase guardada foi pedida e ainda não parou. */
    val tocandoGuardada: Boolean get() = clipePedido

    /** Para os testes e o log: quem tocou a última gravação ("AudioTrack" ou "MediaPlayer"). */
    @Volatile var tocadorDaUltimaGravacao: String? = null
        private set

    /** O que está tocando uma gravação: AudioTrack (WAV PCM, sem mediaserver) ou MediaPlayer (reserva). */
    private class Clipe(val soltar: () -> Unit)

    /**
     * O serviço de acessibilidade conectou (no boot, antes da nossa HOME). Com a chave ligada, o motor de voz abre já e
     * aquece a voz, para estar pronto quando a HOME der o 1º foco: no boot a HOME volta com algo em foco, essa fala
     * abria o motor na hora e esperava a voz carregar (~8 s na Sala, 09/12/2026).
     */
    fun aoConectarServico(c: Context) {
        if (!Extras.ligado(c, Extras.Chave.LER_FOCO)) return
        val app = c.applicationContext
        this.app = app
        esperarLista()
        SpokenPhraseCache.aquecer(app)
        vigiarChave(app)
        if (voz == null) ligar(app)
        // A voz do Google ainda leva ~35 s no boot (medido na Sala, 09/12/2026: o processo dele fica ~15 s parado antes
        // de carregar a voz). Um toque curto agora diz a quem não enxerga que a TV ligou e a HOME já responde.
        SonsCruz.avisar(app, SonsCruz.Som.ABRIR)
    }

    fun aoRetomar(a: Activity) {
        if (TvScreens.isScreen(a, TvScreens.SIMPLE_MODE)) return
        atual = WeakReference(a)
        vigiarChave(a.applicationContext)
        val ligado = Extras.ligado(a, Extras.Chave.LER_FOCO)
        if (!ligado) { soltar(); return }
        val raiz = a.window?.decorView ?: return
        if (raiz.getTag(R.id.voice_focus_listener) != null) return
        // Com o contexto do app, não a Activity: recreate() preserva a janela (e esta etiqueta), e o ouvinte com a 1ª
        // Activity dentro a segurava para sempre (retrato da Sala, 04/12/2026, WindowListeners).
        val app = a.applicationContext
        val ouvinte = ViewTreeObserver.OnGlobalFocusChangeListener { _, novo ->
            if (novo == null || !Extras.ligado(app, Extras.Chave.LER_FOCO)) return@OnGlobalFocusChangeListener
            marcar("1º foco da tela")
            pendente?.get()?.let { raiz.removeCallbacks(it) }
            val r = Runnable { if (novo.isFocused) pedir(textoDe(novo)) }
            pendente = WeakReference(r)
            raiz.postDelayed(r, ESPERA_MS)
        }
        raiz.viewTreeObserver.addOnGlobalFocusChangeListener(ouvinte)
        raiz.setTag(R.id.voice_focus_listener, ouvinte)
        telas.removeAll { it.get() == null }
        telas += WeakReference(raiz)
        this.app = app
        esperarLista()
        SpokenPhraseCache.aquecer(app)
        agendarLigar()
    }

    private fun cancelarAbertura() {
        abrirAgendado?.let { abrirNo?.removeCallbacks(it) }
        abrirAgendado = null; abrirNo = null
    }

    /** Liga o motor de voz um pouco depois: no boot com a chave já ligada, sem disputar a abertura da HOME. */
    private fun agendarLigar() {
        if (voz != null || abrirAgendado != null) return
        val r = Runnable { abrirAgendado = null; app?.let { ligar(it) } }
        abrirAgendado = r
        abrirNo = Handler(Looper.getMainLooper()).also { it.postDelayed(r, ABRIR_DEPOIS_MS) }
    }

    /** Liga ou desliga na tela da frente quando a chave muda, e já diz o item em foco (a própria linha da chave). */
    private fun vigiarChave(app: android.content.Context) {
        if (ouvinteChave != null && ouvinteApp?.get() === app) return
        val o = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, k ->
            if (k != Extras.Chave.LER_FOCO.name) return@OnSharedPreferenceChangeListener
            val a = atual?.get()?.takeIf { !it.isFinishing && !it.isDestroyed }
            if (!Extras.ligado(app, Extras.Chave.LER_FOCO)) { soltar(); return@OnSharedPreferenceChangeListener }
            if (a == null) return@OnSharedPreferenceChangeListener
            aoRetomar(a)
            a.window?.decorView?.findFocus()?.let { pedir(textoDe(it)) }
        }
        ouvinteChave = o; ouvinteApp = WeakReference(app)
        Extras.ouvir(app, o)
    }

    /**
     * A view que muda o que diz SEM mudar o foco (a cruz da home: o foco fica nela e só o item muda por dentro) chama
     * isto a cada troca. O ouvinte global não ouve essas trocas, e com LER_FOCO ligado a home ficava muda (Brainstorm
     * 26/11, item 5). Mesma espera de [ESPERA_MS]: andar rápido pela cruz não vira enxurrada.
     *
     * [curta]: a mesma coisa dita curta e sem nada que muda sozinho (nome do mundo e do item). Boot da Sala (11/12/2026,
     * v496088, 2 reboots): a frase inteira da cruz mudava a cada boot ("aberto há X min", progresso), nunca batia com a
     * gravação e o som só saía quando a voz do Google carregava (~35-45 s). Com a voz fria, sem gravação da frase inteira,
     * toca a da curta; com a voz quente, as duas são gravadas.
     */
    fun anunciar(v: View, curta: String? = null) {
        marcar(if (v.isFocused) "1º aviso da cruz" else "1º aviso da cruz (sem foco)")
        if (!v.isFocused || !Extras.ligado(v.context, Extras.Chave.LER_FOCO)) return
        val raiz = v.rootView ?: return
        pendente?.get()?.let { raiz.removeCallbacks(it) }
        val r = Runnable { if (v.isFocused) pedir(textoDe(v), curta) }
        pendente = WeakReference(r)
        agendar(raiz, r)
    }

    /**
     * Quando a frase da cruz roda. Com algo já pedido, depois de [ESPERA_MS] parado no item (andar rápido não vira
     * enxurrada). A 1ª do processo vai na FRENTE da fila da tela, sem espera: é a cruz dizendo onde a HOME abriu, ninguém
     * andou ainda. Boot da Sala (14/12/2026, v501109, 2 reboots no mudo): o rótulo da cruz saiu em +7,0 s e a frase só
     * foi pedida em +7,7 s, porque além dos 350 ms ela esperou na fila da tela atrás de 3 mensagens de 118-281 ms (log
     * "depois do 1º quadro"); a 1ª fala, em +7,85 s, ficou a 0,15 s do teto de 8 s. Só a cruz: o ouvinte de foco segue
     * com a espera, porque no boot o foco pode passar por um item antes de parar no certo.
     */
    private fun agendar(raiz: View, r: Runnable) {
        // O Handler da view só existe com ela na janela; sem ele (raro), o caminho de sempre.
        val h = raiz.handler
        if (primeiraNaFrente(ultimaFrase) && h != null) h.postAtFrontOfQueue(r) else raiz.postDelayed(r, ESPERA_MS)
    }

    /** A frase da cruz vai sem espera, na frente da fila? Só enquanto nada foi pedido neste processo. */
    internal fun primeiraNaFrente(ultima: String?): Boolean = ultima == null

    /** O que a view em foco diz: a descrição dela, ou os textos visíveis dentro dela (nome, detalhe, valor). */
    fun textoDe(v: View): String {
        v.contentDescription?.takeIf { it.isNotBlank() }?.let { return FalaFoco.frase(listOf(it)) }
        val partes = ArrayList<CharSequence?>()
        fun juntar(x: View, fundo: Int) {
            if (x.visibility != View.VISIBLE || fundo > 4) return
            when {
                x is TextView -> partes += x.text
                x.contentDescription != null && x !== v -> partes += x.contentDescription
                x is ViewGroup -> for (i in 0 until x.childCount) juntar(x.getChildAt(i), fundo + 1)
            }
        }
        juntar(v, 0)
        return FalaFoco.frase(partes)
    }

    private fun ligar(c: Context) {
        if (voz != null) return
        cancelarAbertura()
        val ctx = c.applicationContext
        app = ctx
        lateinit var nova: TextToSpeech
        val abriu = SystemClock.elapsedRealtime()
        Log.i(TAG, "abrindo o motor de voz")
        nova = TextToSpeech(ctx) { s ->
            Log.i(TAG, "motor de voz respondeu ($s) em ${ClockAge.elapsed(abriu, SystemClock.elapsedRealtime())} ms")
            // Um motor trocado (religado ou solto) antes de abrir não mexe no estado do atual.
            if (voz !== nova) return@TextToSpeech
            if (s != TextToSpeech.SUCCESS) {
                // Antes isto só voltava: o motor que não abriu ficava em [voz], [falar] nunca abria outro (voz != null) e a
                // leitura ficava muda até desligar e ligar a chave ou reiniciar o launcher. Agora solta e tenta de novo.
                val motivo = motivoDaFalha(nova, s)
                runCatching { nova.shutdown() }
                voz = null; pronta = false; aquecida = false; aquecerPedido = false
                falhasAbrir++
                motivoUltimaFalha = motivo
                Log.w(TAG, "motor de voz não abriu ($motivo), tentativa $falhasAbrir de $ABRIR_TENTATIVAS" +
                    if (falhasAbrir < ABRIR_TENTATIVAS) "" else "; volta no próximo pedido de fala, ao acender a tela ou ao atualizar o motor")
                ouvirVolta(ctx)
                if (falhasAbrir < ABRIR_TENTATIVAS) agendarLigar()
                return@TextToSpeech
            }
            falhasAbrir = 0
            motivoUltimaFalha = null
            // Voz de acessibilidade (como a do TalkBack), não música: com o padrão (STREAM_MUSIC) a leitura do foco
            // contava como "outro app tocou" para o OuvirServico, que parava de vez a rádio ou o podcast pausado (r27 listen-3).
            runCatching { nova.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()) }
            val r = runCatching { nova.setLanguage(Locale.getDefault()) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
            pronta = r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED
            runCatching { nova.setOnUtteranceProgressListener(Gravador(ctx, nova)) }
            val f = naFila
            val k = naFilaCurta
            if (f != null) { naFila = null; naFilaCurta = null; falar(f, k) } else if (pronta) aquecer(nova, ctx)
        }
        voz = nova
    }

    /** O que dá para saber do erro: o onInit só diz ERROR, então junta qual é o motor padrão e quais estão instalados. */
    private fun motivoDaFalha(tts: TextToSpeech, s: Int): String {
        val padrao = runCatching { tts.defaultEngine }.getOrNull()
        val instalados = runCatching { tts.engines.map { it.name } }.getOrDefault(emptyList())
        return when {
            instalados.isEmpty() -> "status $s, nenhum motor de voz instalado"
            padrao != null && padrao !in instalados -> "status $s, motor padrão $padrao não está instalado (há ${instalados.joinToString()})"
            else -> "status $s, motor ${padrao ?: "?"} não respondeu"
        }
    }

    /**
     * Ouve a tela acender e a instalação ou atualização de app (o motor de voz é um app: a Play atualiza o Google TTS e
     * no boot ele pode ainda não aceitar a ligação). Só é posto depois de uma falha, para não pesar no boot normal. Na
     * volta zera as tentativas e abre o motor; se o app atualizado é o do motor em uso, abre um novo (o antigo perdeu a
     * ligação e só se notaria na próxima fala que falhasse).
     */
    private fun ouvirVolta(c: Context) {
        if (ouvinteVolta != null) return
        val app = c.applicationContext
        val r = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, i: Intent) {
                if (!Extras.ligado(app, Extras.Chave.LER_FOCO)) return
                val pacote = i.data?.schemeSpecificPart
                if (i.action != Intent.ACTION_SCREEN_ON) {
                    val emUso = voz?.let { v -> runCatching { v.defaultEngine }.getOrNull() }
                    if (voz != null && pacote != null && pacote == emUso) {
                        Log.i(TAG, "motor de voz $pacote atualizado: abrindo de novo")
                        runCatching { voz?.shutdown() }
                        voz = null; pronta = false; aquecida = false; aquecerPedido = false
                    }
                }
                if (voz != null) return
                // Instalação de app qualquer também chega aqui (não dá para saber sem QUERY_ALL_PACKAGES se é motor
                // de voz): no máximo 1 volta por minuto por esse caminho, para uma fila de atualizações não virar laço.
                val agora = SystemClock.elapsedRealtime()
                if (i.action != Intent.ACTION_SCREEN_ON) {
                    if (voltaPorPacoteEm != 0L && ClockAge.elapsed(voltaPorPacoteEm, agora) < 60_000) return
                    voltaPorPacoteEm = agora
                }
                Log.i(TAG, "abrindo o motor de voz de novo (${if (i.action == Intent.ACTION_SCREEN_ON) "tela acendeu" else "app $pacote instalado ou atualizado"})")
                falhasAbrir = 0
                ligar(app)
            }
        }
        val telaAcesa = IntentFilter(Intent.ACTION_SCREEN_ON)
        val pacotes = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED); addAction(Intent.ACTION_PACKAGE_REPLACED); addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        }
        runCatching {
            for (f in listOf(telaAcesa, pacotes)) {
                if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(r, f, Context.RECEIVER_NOT_EXPORTED) else app.registerReceiver(r, f)
            }
            ouvinteVolta = r
        }.onFailure { Log.w(TAG, "não deu para ouvir a volta do motor de voz: ${it.safeSummary()}") }
    }

    /**
     * Aquece a voz sem som: o Google TTS só carrega a voz do idioma (~8 s na Sala) na 1ª síntese do processo dele, e
     * quem depende do leitor esperava esse tempo na 1ª seta. Sintetiza uma palavra num arquivo do cache (nada toca);
     * uma fala de verdade que chegar no meio passa na frente (QUEUE_FLUSH em [falar]).
     */
    private fun aquecer(tts: TextToSpeech, c: Context) {
        if (aquecerPedido) return
        aquecerPedido = true
        val arquivo = File(c.cacheDir, "voz-aquecer.wav")
        runCatching { tts.synthesizeToFile("Sofaly", null, arquivo, "aquecer") }
    }

    /**
     * No boot (Sala, 10/12/2026) a 1ª fala da HOME chegou antes de a lista de gravações terminar de ler a pasta, contou
     * como frase nova e esperou o motor do mesmo jeito. Quando a lista termina, a frase que ficou esperando o motor
     * ganha outra chance de tocar da gravação.
     */
    private fun esperarLista() {
        if (SpokenPhraseCache.aoCarregar != null) return
        val tela = Handler(Looper.getMainLooper())
        SpokenPhraseCache.aoCarregar = {
            tela.post {
                val f = naFila
                val c = app
                if (!pronta && f != null && c != null) {
                    gravacaoDe(c, f, naFilaCurta)?.let { tocarGuardada(it, f); naFila = null; naFilaCurta = null }
                }
            }
        }
    }

    // Etapas do boot já anotadas no log (uma linha por etapa e processo).
    private val marcadas = HashSet<String>()

    /**
     * Anota no log, uma vez por processo, quanto depois do início do processo a etapa aconteceu. Boot da Sala (11/12/2026,
     * v495451): a 1ª fala saiu em +16,9 s e nada no log dizia quando a cruz ou o foco pediram a frase.
     */
    fun marcar(etapa: String) {
        // Chamada também das threads do motor de voz e da fila das gravações.
        if (!synchronized(marcadas) { marcadas.add(etapa) }) return
        val ms = SystemClock.elapsedRealtime() - android.os.Process.getStartElapsedRealtime()
        Log.i(TAG, "boot: $etapa em +$ms ms do processo")
    }

    /**
     * Início e fim da 1ª fala que soou, pelo motor ou pela gravação (Sala, 14/12/2026, v500868: sem isso o boot só
     * mostrava o som pelo dumpsys audio). A marca geral diz qual caminho soou primeiro; a do caminho, cada um.
     */
    private fun marcarFala(evento: String, via: String) {
        marcar("1ª fala $evento")
        marcar("1ª fala $evento ($via)")
    }

    /**
     * Uma frase pedida de fora (foco, cruz, chave). A mesma frase de novo em menos de [REPETIDA_MS] não fala outra vez;
     * as chamadas de dentro (fila ao abrir o motor, religar) vão direto a [falar] e não passam por aqui.
     */
    private fun pedir(frase: String, curta: String? = null) {
        if (frase.isEmpty()) return
        marcar("1ª frase pedida")
        val agora = SystemClock.elapsedRealtime()
        // Repetida não fala de novo, salvo quando a 1ª ainda espera o motor sem a curta: o foco da tela pede a frase da
        // cruz sem ela, e a cruz, logo depois, traz a curta que pode tocar gravada (nada soou ainda, então não repete).
        val esperaSemCurta = curta != null && naFila == frase && naFilaCurta == null
        if (frase == ultimaFrase && ClockAge.elapsed(ultimaFraseEm, agora) < REPETIDA_MS && !esperaSemCurta) return
        ultimaFrase = frase; ultimaFraseEm = agora
        falar(frase, curta)
    }

    /** A gravação da frase inteira; sem ela, a da [curta] (mesmo item, sem o texto que muda). Só a lista em memória. */
    private fun gravacaoDe(c: Context, frase: String, curta: String?): File? =
        SpokenPhraseCache.find(c, SpokenPhraseCache.keyFor(c, frase))
            ?: curta?.takeIf { it.isNotEmpty() && it != frase }?.let { SpokenPhraseCache.find(c, SpokenPhraseCache.keyFor(c, it)) }

    private fun falar(frase: String, curta: String? = null) {
        if (frase.isEmpty()) return
        val c = app
        if (pronta && !aquecida) {
            // Motor aberto, voz ainda carregando: a gravação toca na hora; sem gravação, o motor fala quando puder.
            val guardada = c?.let { gravacaoDe(it, frase, curta) }
            if (guardada != null) {
                naFila = null; naFilaCurta = null; tocarGuardada(guardada, frase)
                // A gravação não esquenta o motor: sem isto, a frase que chegou com o motor abrindo tocava da gravação, o
                // aquecimento do onInit não rodava e a 1ª frase SEM gravação esperava a voz carregar inteira (~21 s).
                voz?.let { v -> c?.let { aquecer(v, it) } }
                return
            }
        }
        if (!pronta) {
            // Motor ainda abrindo (no boot, ~30 s): a mesma frase já dita antes toca da gravação, sem esperar por ele.
            val guardada = c?.let { gravacaoDe(it, frase, curta) }
            if (guardada != null) { tocarGuardada(guardada, frase); naFila = null; naFilaCurta = null }
            else {
                pararClipe(); naFila = frase; naFilaCurta = curta
                Log.i(TAG, "frase sem gravação (lista ${if (SpokenPhraseCache.pronta) "lida, ${SpokenPhraseCache.total}" else "ainda lendo"})")
            }
            // Andou antes da abertura adiada: liga agora, quem está usando não espera os 2 s.
            if (voz == null) c?.let { ligar(it) }
            return
        }
        naFila = null; naFilaCurta = null
        pararClipe()
        val tts = voz
        val r = try { tts?.speak(frase, TextToSpeech.QUEUE_FLUSH, null, FALA) } catch (_: Exception) { TextToSpeech.ERROR }
        if (r == TextToSpeech.ERROR) { religar(frase); return }
        if (tts != null && c != null) {
            guardar(tts, c, frase)
            curta?.takeIf { it.isNotEmpty() && it != frase }?.let { guardar(tts, c, it) }
        }
    }

    /**
     * Grava a frase que acabou de ser dita, se ainda não tem gravação: entra na fila do motor DEPOIS da fala (não
     * atrasa nada) e uma fala nova com QUEUE_FLUSH a cancela (onStop apaga o provisório). Só vira gravação em onDone.
     */
    private fun guardar(tts: TextToSpeech, c: Context, frase: String) {
        if (frase.length > SpokenPhraseCache.MAX_CHARS) return
        val chave = SpokenPhraseCache.keyFor(c, frase)
        if (SpokenPhraseCache.find(c, chave) != null) return
        // Na fila: criar a pasta e abrir o arquivo (o motor recebe um descritor aberto aqui) é disco.
        SpokenPhraseCache.fila.rodar {
            runCatching { tts.synthesizeToFile(frase, null, SpokenPhraseCache.temp(c, chave), GUARDAR + chave) }
        }
    }

    /** Ouve o fim das gravações (roda numa thread do motor de voz): só arquivo inteiro vira gravação. */
    private class Gravador(val c: Context, val dono: TextToSpeech) : UtteranceProgressListener() {
        // Começar a dizer a fala da tela (o Google só começa com a voz carregada) ou terminar qualquer síntese = voz
        // quente. Só do motor atual: um aviso atrasado do motor solto não esquenta o motor novo.
        override fun onStart(id: String?) {
            if (id == FALA) marcarFala("começou", "motor")
            if (id == FALA && voz === dono) aquecida = true
        }
        override fun onDone(id: String?) {
            if (id == FALA) marcarFala("terminou", "motor")
            if (voz === dono) aquecida = true
            chave(id)?.let { runCatching { SpokenPhraseCache.commit(c, it) } }
        }
        @Deprecated("Deprecated in Java")
        override fun onError(id: String?) { chave(id)?.let { SpokenPhraseCache.discard(c, it) } }
        override fun onError(id: String?, code: Int) { chave(id)?.let { SpokenPhraseCache.discard(c, it) } }
        override fun onStop(id: String?, interrupted: Boolean) { chave(id)?.let { SpokenPhraseCache.discard(c, it) } }
        private fun chave(id: String?) = id?.takeIf { it.startsWith(GUARDAR) }?.removePrefix(GUARDAR)
    }

    /**
     * Abre a gravação na fila (abrir o arquivo é disco) e já toca ali mesmo: no boot a thread da tela fica ocupada e esperar
     * por ela atrasava o som em ~1 s (Sala, 11/12/2026: 1,9 s entre pedir a frase e tocar). A tela só fica sabendo depois,
     * para guardar o [clipe] e poder parar; se outra frase foi pedida nesse meio tempo, ela para e solta o player.
     */
    private fun tocarGuardada(f: File, frase: String) {
        pararClipe()
        val g = ++geracao
        clipePedido = true
        val pedida = SystemClock.elapsedRealtime()
        val contexto = app
        val tela = Handler(Looper.getMainLooper())
        SpokenPhraseCache.fila.rodar {
            val naFila = SystemClock.elapsedRealtime()
            // Os avisos de fim chegam na thread da tela; se terminar antes de a tela guardar o clipe, isto avisa.
            val acabou = java.util.concurrent.atomic.AtomicBoolean(false)
            var dono: Clipe? = null
            val fim = { marcarFala("terminou", "gravação"); acabou.set(true); tela.post { if (dono != null && clipe === dono) pararClipe() } ; Unit }
            // 1º o AudioTrack: o MediaPlayer no boot esperava o mediaserver (prepare 2,8 s na Sala, 11/12/2026).
            val tocador = (runCatching { pcm(f, g, fim) }.getOrNull()?.let { "AudioTrack" to it }
                ?: runCatching { player(f, g, fim) }.getOrNull()?.let { "MediaPlayer" to it })
            if (tocador == null) {
                // A gravação não tocou (o sistema limpou o cache, ou o arquivo estragou). Antes a frase se perdia: quem
                // pediu já tinha tirado ela da fila do motor, então nada soava, e a chave seguia na lista (a mesma
                // frase falhava de novo a cada vez). Agora a gravação sai da lista e a frase volta para o motor.
                Log.w(TAG, "gravação não tocou: a frase volta para o motor")
                contexto?.let { c -> runCatching { SpokenPhraseCache.forget(c, SpokenPhraseCache.keyOf(f)) } }
                tela.post { if (g == geracao) { clipePedido = false; falar(frase) } }
                return@rodar
            }
            val (nome, clip) = tocador
            dono = clip
            tocadorDaUltimaGravacao = nome
            val tocou = SystemClock.elapsedRealtime()
            marcarFala("começou", "gravação")
            tela.post {
                if (g != geracao) { clip.soltar(); return@post }
                clipe = clip
                if (acabou.get()) { pararClipe(); return@post }
                Log.i(TAG, "fala guardada tocando (motor de voz ${if (pronta) "aberto, voz ainda carregando" else "ainda abrindo"}; " +
                    "$nome, fila ${naFila - pedida} ms, preparo ${tocou - naFila} ms, tela soube +${SystemClock.elapsedRealtime() - tocou} ms)")
            }
        }
    }

    // Mesmo uso da voz do motor (acessibilidade), para não parar a rádio pausada nem fugir do volume do leitor.
    private fun atributos() = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()

    /**
     * Toca o WAV com um AudioTrack estático (amostras já na memória): não passa pelo mediaserver/OMX, que no boot ainda
     * está subindo. Devolve null se o arquivo não é WAV PCM 16 bits, e quem chama tenta o MediaPlayer.
     */
    private fun pcm(f: File, g: Int, fim: () -> Unit): Clipe? {
        val b = f.readBytes()
        val info = WavPcm.read(b) ?: return null
        val canais = if (info.channels == 2) AudioFormat.CHANNEL_OUT_STEREO else AudioFormat.CHANNEL_OUT_MONO
        val at = AudioTrack.Builder()
            .setAudioAttributes(atributos())
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(info.sampleRate).setChannelMask(canais).build())
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(info.dataLength)
            .build()
        try {
            if (at.write(b, info.dataOffset, info.dataLength) != info.dataLength) throw IllegalStateException("escrita curta")
            at.notificationMarkerPosition = info.dataLength / (2 * info.channels)
            at.setPlaybackPositionUpdateListener(object : AudioTrack.OnPlaybackPositionUpdateListener {
                override fun onMarkerReached(t: AudioTrack?) = fim()
                override fun onPeriodicNotification(t: AudioTrack?) {}
            }, Handler(Looper.getMainLooper()))
            // Outra frase pedida enquanto lia: não toca nada (geracao é lida fora da tela, por isso @Volatile).
            if (g != geracao) throw IllegalStateException("frase trocada")
            at.play()
        } catch (e: Exception) {
            runCatching { at.release() }
            throw e
        }
        return Clipe { runCatching { at.stop() }; runCatching { at.release() } }
    }

    /** Reserva: qualquer formato que o sistema toque (lento no boot, ver [pcm]). */
    private fun player(f: File, g: Int, fim: () -> Unit): Clipe {
        val mp = MediaPlayer()
        try {
            mp.setAudioAttributes(atributos())
            mp.setDataSource(f.path)
            mp.prepare()
            mp.setOnCompletionListener { fim() }
            mp.setOnErrorListener { _, _, _ -> fim(); true }
            if (g != geracao) throw IllegalStateException("frase trocada")
            mp.start()
        } catch (e: Exception) {
            runCatching { mp.release() }
            throw e
        }
        return Clipe { runCatching { mp.stop() }; runCatching { mp.release() } }
    }

    private fun pararClipe() {
        geracao++
        clipePedido = false
        val c = clipe ?: return
        clipe = null
        c.soltar()
    }

    /**
     * O processo do Google TTS morreu (falta de memória, atualização da Play, congelado pelo sistema): o TextToSpeech
     * antigo não religa sozinho e toda fala dava "speak failed: not bound to TTS engine" até reiniciar o launcher ou
     * desligar e ligar a chave (Sala, 09/12/2026). Agora a 1ª fala que falha abre um motor novo e é dita quando ele abrir.
     */
    private fun religar(frase: String) {
        val agora = SystemClock.elapsedRealtime()
        val c = app ?: return
        if (ultimaReligada != 0L && ClockAge.elapsed(ultimaReligada, agora) < RELIGAR_INTERVALO_MS) return
        ultimaReligada = agora
        runCatching { voz?.shutdown() }
        voz = null; pronta = false; aquecida = false; aquecerPedido = false
        naFila = frase; naFilaCurta = null
        ligar(c)
    }

    /** Chave desligada: tira os ouvintes e solta o motor de voz. */
    private fun soltar() {
        for (ref in telas) {
            val raiz = ref.get() ?: continue
            val o = raiz.getTag(R.id.voice_focus_listener) as? ViewTreeObserver.OnGlobalFocusChangeListener ?: continue
            try { raiz.viewTreeObserver.removeOnGlobalFocusChangeListener(o) } catch (_: Exception) {} // limpeza: se o ouvinte já foi solto, não há o que fazer
            raiz.setTag(R.id.voice_focus_listener, null)
        }
        telas.clear()
        pendente = null
        naFila = null; naFilaCurta = null
        cancelarAbertura()
        ultimaReligada = 0L
        falhasAbrir = 0
        motivoUltimaFalha = null
        ouvinteVolta?.let { o -> app?.let { runCatching { it.unregisterReceiver(o) } } }
        ouvinteVolta = null; voltaPorPacoteEm = 0L
        ultimaFrase = null; ultimaFraseEm = 0L
        pararClipe()
        voz?.shutdown(); voz = null; pronta = false; aquecida = false; aquecerPedido = false
    }
}
