package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import android.app.Activity
import android.content.Intent
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.ToneGenerator
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import br.paulo.tvlauncher.alarm.AcenderTela
import br.paulo.tvlauncher.alarm.AcordarOuvindo
import br.paulo.tvlauncher.alarm.AlarmScreenLogic
import br.paulo.tvlauncher.alarm.AlarmeGarantia
import br.paulo.tvlauncher.alarm.Despertador
import br.paulo.tvlauncher.alarm.RingingAlarm
import br.paulo.tvlauncher.alarm.SomAlarme
import br.paulo.tvlauncher.family.CanalDespertar
import br.paulo.tvlauncher.network.Cenas
import br.paulo.tvlauncher.network.LgNetcast
import br.paulo.tvlauncher.network.TvWakeRetry
import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.player.PlayerCarga
import br.paulo.tvlauncher.player.PlayerEngine
import br.paulo.tvlauncher.screensaver.RelogioTela
import br.paulo.tvlauncher.settings.Fontes

/**
 * A tela que aparece quando um alarme toca: acende a tela (e, pelo HDMI-CEC, normalmente liga a TV), mostra a hora
 * e toca o som até alguém apertar Parar ou Soneca. Sem ninguém, para sozinha em 10 min.
 * Voltar = Soneca (para um toque sem querer não desligar o alarme).
 * Também é a tela do fim do timer (EXTRA_TIMER, ver Timer.kt): aí só tem "Parar" e o Voltar também para.
 */
class AlarmeTocandoActivity : Activity() {
    companion object {
        const val EXTRA_TIMER = Timer.EXTRA_TIMER
        /** O toque anterior deixou o Ouvir pausado e este, que estava na fila, resolve: um timer volta, um despertador para. */
        private const val EXTRA_OUVIR_PAUSADO = "ouvirPausado"
        private const val CHAVE_FILA = "filaDeToques"
    }
    private var timer = false
    private var nomeTimer = ""
    private val ui = Handler(Looper.getMainLooper())
    private var id = 0
    /** O instante do toque (0 = sem hora, ex.: teste pelo adb): acha os alarmes marcados para o mesmo minuto. */
    private var previsto = 0L
    /** Título com o nome do alarme ou do timer: um timer que acaba durante este junta o nome dele aqui. */
    private var titulo: TextView? = null
    /** Esta tela pausou o "Ouvir" (rádio, podcast) para o fim do timer: devolve ao fechar. */
    @Volatile private var pausouOuvir = false   // escrito na thread de fundo do calarOuvir, lido no onDestroy
    private var player: MediaPlayer? = null
    private var canal: androidx.media3.exoplayer.ExoPlayer? = null   // ideia 30: o áudio do último canal no lugar do som
    // O som suave já assumiu (20 s sem canal, ou erro): a busca da fonte que chega depois não abre mais nada. Antes ela
    // abria o canal POR CIMA do som suave e os dois tocavam juntos até o Parar (caça 02/12/2026).
    private var desistiuDoCanal = false
    private val canalNaoAbriu = Runnable { Log.i("TvLauncher.Alarme", "canal não abriu em 20 s: som suave"); trocarParaSom() }
    private var bip: ToneGenerator? = null
    private var bipNivel = -1   // volume (0-100) com que o [bip] foi criado
    private var volume: AlarmeGarantia.Volume? = null   // o que o alarme mudou no volume da TV, para devolver ao parar

    // Plano B do som: se o arquivo não abrir, um bipe a cada 1,2 s. Também segue a rampa: o ToneGenerator só aceita
    // volume na criação, então é recriado quando o nível sobe 10 pontos (o primeiro bipe sai baixo, não no máximo).
    private val bipar = object : Runnable {
        override fun run() {
            val nivel = (volumeRampa() * 10).toInt().coerceIn(1, 10) * 10
            if (nivel != bipNivel) {
                bip?.release()
                bip = runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, nivel) }.getOrNull()
                bipNivel = nivel
            }
            bip?.startTone(ToneGenerator.TONE_PROP_BEEP2, 700)
            ui.postDelayed(this, 1200)
        }
    }
    private val desistir = Runnable { parar(falar = false) }   // ninguém apareceu: sem "Bom dia" para a sala vazia
    private var rampa: Runnable? = null   // guardado para poder parar a rampa de volume quando a tela fecha

    // Insiste em ligar a TV pelo HDMI-CEC (TvWakeRetry.kt): o Android pede uma vez só e a LG às vezes não ouve.
    @Volatile private var tocando = false
    @Volatile private var alguemMexeu = false
    private var tentativasTv = 0
    private val ligarTv = object : Runnable {
        override fun run() {
            if (!TvWakeRetry.tentar(tocando, alguemMexeu)) return
            tentativasTv++
            val app = applicationContext
            val n = tentativasTv
            Fundo.rodar("alarme-cec") {
                // Fila do nosso shell (uid 2000): o app sozinho não tem a permissão HDMI_CEC.
                val r = TvShell.run(app, TvWakeRetry.COMANDO, 15_000)
                Log.i("TvLauncher.Alarme", "ligar a TV pelo CEC, tentativa $n: ${if (r == null) "sem shell" else "pedido"}")
                // LG de olho (Sofy, ideia 29): na última tentativa, com ninguém tendo mexido, a LG pareada está na rede?
                // Só com a LG pareada (sem ela não dá para saber se a tela acendeu: não inventamos o resultado).
                if (TvWakeRetry.proxima(n) == null && br.paulo.tvlauncher.network.VolumeLg.configurado(app)) {
                    Thread.sleep(20_000)
                    if (tocando && !alguemMexeu) br.paulo.tvlauncher.observer.SofyBusTv.emit(app, br.paulo.tvlauncher.observer.SofyBus.Source.DEVICE,
                        "tv_wake", ok = br.paulo.tvlauncher.network.VolumeLg.naRede(app))
                }
            }
            TvWakeRetry.proxima(tentativasTv)?.let { ui.postDelayed(this, it) }
        }
    }

    /**
     * Toques que chegaram enquanto esta tela já tocava (ex.: o timer acaba durante o alarme). A tela é "singleInstance":
     * o Android entrega o pedido novo em onNewIntent, na MESMA tela, e antes ele era ignorado (o timer se perdia).
     * Agora fica na fila e abre logo depois que esta fechar. A fila atravessa a recriação da tela (a TV ligando pelo
     * HDMI-CEC muda a configuração): antes ela se perdia ali e o timer que chegou durante o alarme não tocava (caça
     * 02/12/2026, ângulo memória).
     */
    private val fila = ArrayList<Intent>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        restaurarFila(savedInstanceState)
        // Acende a tela mesmo com o Chromecast em standby e não deixa apagar enquanto toca.
        AcenderTela.em(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        id = intent.getIntExtra(Despertador.EXTRA_ID, 0)
        timer = intent.getBooleanExtra(EXTRA_TIMER, false)
        previsto = intent.getLongExtra(AlarmeGarantia.EXTRA_PREVISTO, 0L)
        if (savedInstanceState == null) br.paulo.tvlauncher.observer.SofyBusTv.emit(this, br.paulo.tvlauncher.observer.SofyBus.Source.ALARM, if (timer) "timer_rang" else "rang", detail = if (timer) "" else id.toString())
        // Ideia 15 (estudo global 20/11): avisa no celular de quem cuida, se o aviso estiver ligado no painel (desligado de fábrica).
        if (!timer && savedInstanceState == null) Avisos.enviar(applicationContext, Avisos.Tipo.ALARME_TOCOU,
            getString(R.string.aviso_alarme_tocou_titulo), getString(R.string.aviso_alarme_tocou_texto,
                TimeText.clock(System.currentTimeMillis())))
        // savedInstanceState != null = a MESMA tela sendo recriada (mudança de configuração quando a TV liga pelo HDMI-CEC,
        // ou o Android refazendo a tela): o toque já foi conferido e marcado na 1ª vez, e precisa continuar tocando.
        if (!timer && savedInstanceState == null) {
            // Alarme à prova de falha (AlarmeGarantia): o mesmo toque entregue duas vezes não toca de novo, e um toque
            // que chegou tarde demais (o relógio pulou para frente) não acorda a casa fora de hora: vira o aviso
            // "não tocou porque a TV estava desligada". Aberto pela conferência (EXTRA_JA_CONFERIDO): ela já decidiu
            // que ainda dá para tocar, então não confere o atraso de novo (uns segundos a mais não podem calar o alarme).
            if (AlarmeGarantia.jaTocou(this, previsto)) { Log.i("TvLauncher.Alarme", "toque repetido (id $id): ignorado"); finish(); return }
            // Armado inexato (Play sem alarme exato): o Android entrega até 1 h depois, e isso não é "atrasado".
            if (!intent.getBooleanExtra(AlarmeGarantia.EXTRA_JA_CONFERIDO, false) &&
                AlarmeGarantia.atrasado(previsto, inexato = intent.getBooleanExtra(AlarmeGarantia.EXTRA_INEXATO, false))) {
                Log.i("TvLauncher.Alarme", "toque chegou ${(System.currentTimeMillis() - previsto) / 60000} min atrasado: vira aviso")
                AlarmeGarantia.desistiuAtrasado(this, id, previsto)
                finish(); return
            }
            AlarmeGarantia.marcarTocou(this, previsto)
        }
        if (timer) {
            // Tira os que acabaram (pode ser mais de um) e arma o próximo (ideia 31: até 3 timers).
            if (savedInstanceState == null) nomeTimer = Timer.tocou(this)
            else nomeTimer = savedInstanceState.getString("nomeTimer", "")
        }
        pausouOuvir = savedInstanceState?.getBoolean("pausouOuvir") == true
        if (savedInstanceState == null) calarOuvir()
        setContentView(montar())
        tocarSom()
        ui.postDelayed(desistir, 10 * 60_000L)
        tocando = true
        RingingAlarm.active = true   // rotina ou lembrete que abre tela sozinho espera esta fechar (não a manda para a soneca)
        TvWakeRetry.proxima(0)?.let { ui.postDelayed(ligarTv, it) }
        Log.i("TvLauncher.Alarme", if (timer) "timer acabou ('$nomeTimer')" else "tocando (id $id)")
    }

    // Recriada (TV ligando pelo HDMI-CEC): o nome do timer já saiu da lista em Timer.tocou, então vem daqui.
    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out); out.putString("nomeTimer", nomeTimer); out.putBoolean("pausouOuvir", pausouOuvir)
        out.putParcelableArrayList(CHAVE_FILA, ArrayList(fila))
    }

    private fun restaurarFila(salvo: Bundle?) {
        val l = salvo?.let {
            if (android.os.Build.VERSION.SDK_INT >= 33) it.getParcelableArrayList(CHAVE_FILA, Intent::class.java)
            else @Suppress("DEPRECATION") it.getParcelableArrayList<Intent>(CHAVE_FILA)
        } ?: return
        fila.clear(); fila.addAll(l)
    }

    private fun montar(): View {
        val alarme = Despertador.listar(this).firstOrNull { it.id == id }
        val coluna = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            clipChildren = false   // o botao com foco cresce um pouco: nao pode ser cortado
            clipToPadding = false
        }
        // Rótulo pequeno em cima (SECAO), a hora no desenho da HOME e do protetor (hora cheia forte, ":" apagado, minuto
        // fino; RelogioTela) e o nome do despertador embaixo, no tamanho de título (sistema de design, 12/11/2026).
        coluna.addView(Estilo.texto(this, Estilo.Papel.SECAO, getString(if (timer) R.string.at_timer else R.string.at_despertador)).apply {
            gravity = Gravity.CENTER
            setTextColor(Estilo.TEXTO_2)   // rótulo, não marca: cinza claro (crítica de design 19/11/2026)
        })
        coluna.addView(RelogioTela(this, data = false).apply {
            format12Hour = "HH:mm"; format24Hour = "HH:mm"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 120f)
            setTextColor(Estilo.TEXTO)
            typeface = Fontes.nunito(200)
            includeFontPadding = false
            gravity = Gravity.CENTER   // numa coluna vertical cada linha ocupa a largura toda: o texto precisa se centralizar
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        // Dois alarmes no mesmo minuto tocam nesta tela só: o nome de cada um aparece ("Paulo e Maria").
        val nomes = if (alarme == null) "" else (listOf(alarme) + Despertador.juntos(this, id, previsto))
            .map { it.nome.trim() }.filter { it.isNotEmpty() }.distinct().joinToString(getString(R.string.dur_e))
        coluna.addView(Estilo.texto(this, Estilo.Papel.TITULO,
            if (timer) nomeTimer.ifBlank { getString(R.string.tm_tempo_esgotado) } else nomes.ifBlank { getString(R.string.al_titulo) }).apply {
            setPaddingRelative(0, dp(8), 0, dp(40))
            gravity = Gravity.CENTER
            titulo = this
        })
        val parar = botao(getString(R.string.al_parar)) { parar() }
        val soneca = botao(getString(R.string.al_soneca)) { soneca() }
        coluna.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_HORIZONTAL   // no timer só há um botão: centralizado embaixo da hora
            clipChildren = false
            addView(parar, LinearLayout.LayoutParams(dp(220), LinearLayout.LayoutParams.WRAP_CONTENT).apply { if (!timer) marginEnd = dp(24) })
            if (!timer) addView(soneca, LinearLayout.LayoutParams(dp(220), LinearLayout.LayoutParams.WRAP_CONTENT))
        })
        ui.post { parar.requestFocus() }
        return FrameLayout(this).apply {
            clipChildren = false
            background = Estilo.fundoTela(context)   // o grafite da HOME (sistema de design)
            addView(coluna, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        }
    }

    private var inicioRampa = 0L
    private var segRampa = 0

    // Rampa: o volume vai de 5% a 100% em [segRampa] segundos, em passos de 1 s (curva ao quadrado: o ouvido percebe o
    // volume em escala logarítmica, então linear soaria "pulando" no começo). Vale para o som e para o canal.
    private fun volumeRampa(): Float = if (segRampa <= 0) 1f else {
        val agora = System.currentTimeMillis()
        // Com a LG controlada, o som só começa a subir quando ela está pronta (ver LgNetcast.inicioRampaApp).
        val base = LgNetcast.inicioRampaApp(inicioRampa, volume?.lg?.prontaEm, agora)
        val x = ((agora - base) / (segRampa * 1000f)).coerceIn(0f, 1f)
        0.05f + 0.95f * x * x
    }

    private fun aplicarVolume(v: Float) { player?.setVolume(v, v); canal?.volume = v }

    private fun tocarSom() {
        val alarme = if (timer) null else Despertador.listar(this).firstOrNull { it.id == id }
        // Nunca começa no volume cheio (Paulo, 19/11/2026: "sobe gradualmente, evita som máximo para não assustar"): mesmo
        // com "Toque: direto", o som do alarme sobe em pelo menos RAMPA_MIN_SEG. Não depende da LG aceitar as teclas de
        // volume pela rede (no toque de 19/11 ela não aceitou o "baixar" e ficou no 17).
        segRampa = if (alarme == null) 0 else maxOf(alarme.rampa, br.paulo.tvlauncher.alarm.SomAlarme.RAMPA_MIN_SEG)
        inicioRampa = System.currentTimeMillis()
        // Volume garantido: tira do mudo e sobe a TV até o mínimo escolhido (só no despertador; o timer fica como está).
        if (!timer) volume = AlarmeGarantia.subirVolume(this, segRampa)
        if (alarme?.som == SomAlarme.CANAL) { tocarCanal(); return }
        if (alarme != null && SomAlarme.deFora(alarme.som)) { tocarOuvir(alarme.som); return }
        tocarArquivo(alarme?.som ?: 0)
    }

    /** Ideia 30: procura o último canal (cache da lista, fora da thread da tela) e toca só o áudio dele. */
    private fun tocarCanal() {
        val app = applicationContext
        ui.postDelayed(canalNaoAbriu, 20_000)
        Fundo.rodar("Alarme-canal") {
            val c = runCatching {
                CanalDespertar.escolher(PlayerCarga.canaisDoCache(app), PlayerArmazem.ultimoCanal(app), PlayerArmazem.parental(app))
            }.getOrNull()
            runOnUiThread {
                if (isDestroyed || isFinishing || desistiuDoCanal) return@runOnUiThread
                if (c == null) { trocarParaSom(); return@runOnUiThread }
                Log.i("TvLauncher.Alarme", "acordando com o canal ${c.numero}")
                // O mesmo motor e a mesma fonte do player de TV (o User-Agent do canal), sem foco de áudio: nada para
                // disputar às 6 da manhã.
                val http = PlayerEngine.data(this, userAgent = c.agenteUsuario, readTimeoutMs = 15_000)
                // LiveLoadPolicy: a recusa (403) volta na hora, sem repetir o pedido, e sobra tempo dos 20 s para o outro formato.
                val fabrica = androidx.media3.exoplayer.source.DefaultMediaSourceFactory(http)
                    .setLoadErrorHandlingPolicy(br.paulo.tvlauncher.player.LiveLoadPolicy())
                val fonte = br.paulo.tvlauncher.alarm.AlarmChannelSource.of(this, c.url)
                canal = PlayerEngine.build(this, contentType = androidx.media3.common.C.AUDIO_CONTENT_TYPE_MUSIC, audioFocus = false).also { p ->
                    p.addListener(object : androidx.media3.common.Player.Listener {
                        override fun onPlaybackStateChanged(estado: Int) {
                            if (estado == androidx.media3.common.Player.STATE_READY) ui.removeCallbacks(canalNaoAbriu)
                        }
                        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                            val outro = fonte.next(error)
                            if (outro == null) {
                                Log.i("TvLauncher.Alarme", "canal falhou (${error.errorCodeName}): som suave"); trocarParaSom(); return
                            }
                            Log.i("TvLauncher.Alarme", "canal falhou (${error.errorCodeName}): tenta o outro formato")
                            p.setMediaSource(fabrica.createMediaSource(outro.item())); p.prepare()
                        }
                    })
                    p.setMediaSource(fabrica.createMediaSource(fonte.current.item()))
                    p.volume = volumeRampa()
                    p.prepare()
                    p.playWhenReady = true
                }
                armarRampa()
            }
        }
    }

    /** Acordar com a rádio ou o podcast ([AcordarOuvindo]): o mesmo caminho do canal, com o endereço escolhido. */
    private fun tocarOuvir(som: Int) {
        val app = applicationContext
        ui.postDelayed(canalNaoAbriu, 20_000)
        Fundo.rodar("Alarme-ouvir") {
            val u = AcordarOuvindo.fonte(app, som)
            runOnUiThread {
                if (isDestroyed || isFinishing || desistiuDoCanal) return@runOnUiThread
                if (u == null) { trocarParaSom(); return@runOnUiThread }
                Log.i("TvLauncher.Alarme", "acordando com ${if (som == SomAlarme.RADIO) "a rádio" else "o podcast"}")
                tocarEndereco(u, Http.USER_AGENT)
            }
        }
    }

    /** Toca só o áudio de [url], sem foco de áudio (nada para disputar às 6 da manhã), na rampa do alarme. */
    private fun tocarEndereco(url: String, agente: String) {
        val http = PlayerEngine.data(this, userAgent = agente, readTimeoutMs = 15_000)
        val item = PlayerEngine.item(url).build()
        canal = PlayerEngine.build(this, contentType = androidx.media3.common.C.AUDIO_CONTENT_TYPE_MUSIC, audioFocus = false).also { p ->
            p.addListener(object : androidx.media3.common.Player.Listener {
                override fun onPlaybackStateChanged(estado: Int) {
                    if (estado == androidx.media3.common.Player.STATE_READY) ui.removeCallbacks(canalNaoAbriu)
                }
                override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                    Log.i("TvLauncher.Alarme", "endereço falhou (${error.errorCodeName}): som suave"); trocarParaSom()
                }
            })
            p.setMediaSource(androidx.media3.exoplayer.source.DefaultMediaSourceFactory(http).createMediaSource(item))
            p.volume = volumeRampa()
            p.prepare()
            p.playWhenReady = true
        }
        armarRampa()
    }

    /** O canal não abriu (ou não existe): solta o canal e toca o som suave, sem perder a rampa nem o volume garantido. */
    private fun trocarParaSom() {
        desistiuDoCanal = true
        ui.removeCallbacks(canalNaoAbriu)
        canal?.release(); canal = null
        if (player == null && preparando == null && !isDestroyed) tocarArquivo(0)
    }

    private fun armarRampa() {
        if (segRampa <= 0 || rampa != null) return
        rampa = object : Runnable {
            override fun run() {
                val v = volumeRampa()
                aplicarVolume(v)
                if (v < 1f) ui.postDelayed(this, 1000)
            }
        }.also { ui.post(it) }
    }

    /** O som do arquivo enquanto o mediaserver o prepara (fora da thread da tela); vira [player] quando fica pronto. */
    private var preparando: MediaPlayer? = null

    private fun tocarArquivo(som: Int) {
        if (preparando != null) return
        preparando = SomAlarme.criarSemEsperar(this, som) { mp ->
            preparando = null
            if (isDestroyed) { mp?.release(); return@criarSemEsperar }
            if (mp != null) {
                player = mp
                aplicarVolume(volumeRampa())
                mp.start()
                armarRampa()
                return@criarSemEsperar
            }
            // Último recurso (arquivo não abriu): bipe pelo stream de música, que sai pelo HDMI.
            Log.i("TvLauncher.Alarme", "som do app falhou: usando bipe")
            ui.post(bipar)   // o bipar cria o ToneGenerator já no volume da rampa
        }
    }

    /**
     * O som do "Ouvir" (rádio, podcast, som para dormir, no processo ":player") não pede o foco de áudio a este, e o
     * alarme não pede foco a ninguém: os dois tocavam juntos, o ruído da noite por cima do despertador (caça 03/12/2026).
     * Despertador: o Ouvir PARA (a noite acabou; acordar com a rádio toca pela própria tela). Timer: só PAUSA e volta
     * quando a tela fecha (quem ouvia um podcast cozinhando continua de onde estava).
     */
    private fun calarOuvir() {
        val app = applicationContext
        val doTimer = timer
        if (intent.getBooleanExtra(EXTRA_OUVIR_PAUSADO, false)) {
            if (doTimer) pausouOuvir = true
            else br.paulo.tvlauncher.listen.OuvirEstado.comandar(app, br.paulo.tvlauncher.listen.OuvirEstado.PARAR)
            return
        }
        Fundo.rodar("alarme-ouvir") {
            if (br.paulo.tvlauncher.listen.OuvirEstado.ler(app)?.tocando != true) return@rodar
            Log.i("TvLauncher.Alarme", "Ouvir tocando: ${if (doTimer) "pausa" else "para"} para o alarme")
            br.paulo.tvlauncher.listen.OuvirEstado.comandar(app,
                if (doTimer) br.paulo.tvlauncher.listen.OuvirEstado.PAUSAR_E_VOLTAR else br.paulo.tvlauncher.listen.OuvirEstado.PARAR)
            if (doTimer) pausouOuvir = true   // direto: pelo runOnUiThread a tela podia fechar antes e o pedido de voltar não ia
        }
    }

    private fun pararSom() {
        preparando?.release()
        preparando = null
        player?.release()
        player = null
        ui.removeCallbacks(canalNaoAbriu)
        canal?.release()
        canal = null
        rampa?.let { ui.removeCallbacks(it) }   // sem isso a rampa seguia rodando 1x/s depois de a tela fechar
        rampa = null
        ui.removeCallbacks(bipar)
        bip?.release()
        bip = null; bipNivel = -1
        AlarmeGarantia.devolverVolume(this, volume)   // devolve como estava (se ninguém mexeu no volume durante o alarme)
        volume = null
    }

    /**
     * Já houve decisão (Parar, Soneca, ninguém apareceu): a tela fecha sem pendência. Sem ela, quem fecha a tela por
     * outro caminho ainda resolve o toque em [onUserLeaveHint] / [onDestroy].
     */
    private var decidido = false

    private fun parar(falar: Boolean = true) {
        decidido = true
        br.paulo.tvlauncher.observer.SofyBusTv.emit(this, br.paulo.tvlauncher.observer.SofyBus.Source.ALARM, if (falar) "stopped" else "nobody_came")
        if (timer) { finish(); return }
        val alarme = Despertador.listar(this).firstOrNull { it.id == id }
        // Os outros alarmes do mesmo minuto tocaram nesta tela: o "Bom dia" e a cena de cada um também valem.
        val todos = listOfNotNull(alarme) + Despertador.juntos(this, id, previsto)
        val bomDia = todos.any { it.bomDia } && falar
        // Com o "Bom dia" falando logo em seguida, o volume da TV só volta ao que era depois que ele termina.
        if (bomDia) { AlarmeGarantia.devolverVolume(this, volume, AlarmeGarantia.ESPERA_BOM_DIA_MS); volume = null }
        Despertador.tocou(this, id, previsto)
        // "Bom dia" (05/11/2026): abre a previsão, que fala a saudação, a hora, o tempo e a agenda de hoje.
        // Só no Parar: a soneca (e o Voltar, que é soneca) não fala nada, a pessoa quer dormir mais 10 min.
        if (bomDia) startActivity(Intent(this, PrevisaoActivity::class.java)
            .putExtra(PrevisaoActivity.EXTRA_BOM_DIA, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        // Cena ao parar (14/11/2026, ideia 5): acende a luz, abre o canal... Só no Parar de alguém (não no "ninguém apareceu").
        if (falar) todos.map { it.cena }.filter { it.isNotBlank() }.distinct().forEach { Cenas.rodar(applicationContext, it, "despertador") }
        finish()
    }

    private fun soneca() {
        decidido = true
        br.paulo.tvlauncher.observer.SofyBusTv.emit(this, br.paulo.tvlauncher.observer.SofyBus.Source.ALARM, "snoozed", detail = id.toString())
        Despertador.soneca(this, id, previsto = previsto)
        finish()
    }

    // Qualquer tecla = alguém está vendo a TV: para de pedir para ligá-la.
    override fun onUserInteraction() { super.onUserInteraction(); alguemMexeu = true }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK) { if (timer) parar() else soneca(); return true }
        return super.onKeyDown(keyCode, event)
    }

    /**
     * HOME (ou outra tela que a pessoa abriu) com o alarme tocando: antes a tela ia para trás e o som seguia tocando
     * escondido por até 10 min, sem botão para parar. Agora sair = Soneca (o mesmo do Voltar e do botão de energia nos
     * despertadores de celular); no timer, sair = Parar (ele só tem Parar). Só a escolha da pessoa chama isto: a TV
     * acendendo pelo CEC ou a tela sendo recriada não.
     */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (decidido || isFinishing || !tocando) return
        Log.i("TvLauncher.Alarme", "a pessoa saiu da tela do alarme: ${if (timer) "parar" else "soneca"}")
        if (timer) parar() else soneca()
    }

    override fun onNewIntent(novo: Intent) {
        super.onNewIntent(novo)
        when (AlarmScreenLogic.novoToque(timer, id, novo.getBooleanExtra(EXTRA_TIMER, false), novo.getIntExtra(Despertador.EXTRA_ID, 0))) {
            AlarmScreenLogic.NovoToque.MESMO -> return   // o mesmo toque de novo (ex.: o Android repetiu o pedido): já está tocando
            AlarmScreenLogic.NovoToque.JUNTAR_TIMER -> {
                // Outro timer acabou com esta tela aberta: tira os vencidos e ARMA o próximo (antes o pedido era jogado
                // fora e o terceiro timer nunca tocava), e o nome dele aparece junto.
                val mais = Timer.tocou(this)
                Log.i("TvLauncher.Alarme", "outro timer acabou durante este ('$mais')")
                nomeTimer = AlarmScreenLogic.juntarNomes(nomeTimer, mais, getString(R.string.dur_e))
                titulo?.text = nomeTimer.ifBlank { getString(R.string.tm_tempo_esgotado) }
                ui.removeCallbacks(desistir); ui.postDelayed(desistir, 10 * 60_000L)   // os 10 min contam do timer novo
            }
            AlarmScreenLogic.NovoToque.FILA -> {
                Log.i("TvLauncher.Alarme", "outro toque chegou durante este: fica para depois")
                fila.add(novo)
            }
        }
    }

    override fun onDestroy() {
        // Fechou sem decisão (o sistema encerrou a tela depois de ela começar a tocar): o toque conta como tocado, senão
        // um alarme de uma vez só ficava ligado e tocava de novo amanhã, e o próximo não era agendado.
        if (isFinishing && tocando && !decidido && !timer) runCatching { Despertador.tocou(applicationContext, id, previsto) }
        tocando = false
        ui.removeCallbacks(ligarTv)
        pararSom()
        ui.removeCallbacks(desistir)
        // Abre os toques da fila só agora, com esta tela já fechada (senão o Android os entregaria a ela de novo). Depois,
        // o que rotinas e lembretes pediram para abrir enquanto o alarme tocava (RingingAlarm).
        if (isFinishing) {
            // Com outro toque na fila a rádio não volta agora (voltaria por cima dele): quem decide é a próxima tela.
            if (pausouOuvir) fila.firstOrNull()?.putExtra(EXTRA_OUVIR_PAUSADO, true)
                ?: br.paulo.tvlauncher.listen.OuvirEstado.comandar(applicationContext, br.paulo.tvlauncher.listen.OuvirEstado.VOLTAR_SE_LIVRE)
            for (i in fila + RingingAlarm.release()) {
                try { applicationContext.startActivity(Intent(i).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                catch (e: Exception) { Log.w("TvLauncher.Alarme", "não reabri o toque da fila: ${e.safeSummary()}") }
            }
        }
        fila.clear()
        super.onDestroy()
    }

    // Botão em pílula, como os botões do resto do sistema (Estilo.botao), só que maior: aqui é a única coisa na tela e
    // tem de ser lido de longe, meio dormindo. Foco = pílula branca com texto escuro e cresce um pouco.
    private fun botao(rotulo: String, aoClicar: () -> Unit) = Estilo.texto(this, Estilo.Papel.CORPO, rotulo).apply {
        textSize = 20f
        gravity = Gravity.CENTER
        setPaddingRelative(dp(18), dp(16), dp(18), dp(16))
        isFocusable = true
        isClickable = true
        Estilo.comoBotao(this)
        val normal = Estilo.fundo(context, Estilo.SUPERFICIE_ALTA, Estilo.RAIO)
        val focado = Estilo.fundo(context, Estilo.FOCO, Estilo.RAIO)
        background = normal
        setOnClickListener { aoClicar() }
        setOnFocusChangeListener { v, f ->
            v.background = if (f) focado else normal
            (v as TextView).setTextColor(if (f) Estilo.TEXTO_SOBRE_FOCO else Estilo.TEXTO)
            v.typeface = Estilo.fonte(if (f) 600 else 500)
            v.animate().scaleX(if (f) 1.06f else 1f).scaleY(if (f) 1.06f else 1f).setDuration(Estilo.FOCO_MS).start()
        }
    }


    private fun texto(sp: Float, cor: Int) = TextView(this).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        setTextColor(cor)
    }

}
