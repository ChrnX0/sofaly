package br.paulo.tvlauncher.alarm

import br.paulo.tvlauncher.safeSummary
import br.paulo.tvlauncher.TvShell
import br.paulo.tvlauncher.TvAccessibility
import br.paulo.tvlauncher.TvIdle
import android.accessibilityservice.AccessibilityService
import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import br.paulo.tvlauncher.alarm.Desligamento
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.Prefs
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.txt

/**
 * Desligar sozinha (05/11/2026, ideia aprovada no brainstorm): depois de X minutos sem NINGUÉM apertar o controle, a
 * TV avisa por 60 s ("vai desligar, aperte qualquer botão") e então desliga. É o "ainda está assistindo?" da Netflix,
 * para a TV que ficou ligada com todo mundo dormindo.
 *
 * - "Sem uso" = nenhuma tecla do controle E nenhum som tocando. Quem vê as teclas é o serviço de acessibilidade
 *   (AutorizaShizukuService), que chama [atividade] a cada tecla; o painel no navegador também conta (PainelControle).
 *   Som tocando em qualquer app (filme, novela, YouTube, TV ao vivo) também é uso desde 15/11/2026 (a família reclamou
 *   do aviso no meio do filme), com o teto de [AutoDesligarRegra.TETO_MIDIA_MIN] para a TV esquecida ligada à noite.
 *   A regra pura fica em AutoDesligarRegra.
 * - Sem o serviço de acessibilidade ligado ninguém veria as teclas, então NÃO desliga (desligaria no meio do uso).
 * - Custo: nenhum por tecla (só grava a hora); um único agendamento na thread da tela, que dorme até o prazo.
 * - Desligar = apagar a tela (o Chromecast manda a TV entrar em standby pelo HDMI-CEC, como o botão de ligar do
 *   controle). Três caminhos, na ordem: ação de acessibilidade "bloquear tela", lockNow do Device Owner, e a tecla
 *   SLEEP pelo nosso shell. Para no primeiro que apagar a tela de fato.
 * Valor em minutos nas preferências "launcher" (chave [CHAVE]); 0 = desligado. Padrão [PADRAO_MIN] = 1 h parada, até
 * 3 h com som (ideia 80: 3 h em 14/11/2026; 1 h sem som desde 11/12/2026, o teto de 3 h para a TV esquecida com som
 * continua). Quem já escolheu um tempo ou "Nunca" tem a chave gravada e continua assim: o padrão só vale sem chave.
 */
object AutoDesligar {
    private const val TAG = "TvLauncher.AutoDesl"
    /** O ajuste (chave, opções, padrão) mora no [AutoOffSetting], no :system: os hábitos da Sofy leem sem esta tela. */
    const val CHAVE = AutoOffSetting.KEY
    val OPCOES = AutoOffSetting.OPTIONS
    const val AVISO_S = 60
    const val PADRAO_MIN = AutoOffSetting.DEFAULT_MIN

    private val principal = Handler(Looper.getMainLooper())
    /** A hora da última tecla mora no [TvIdle] (no :core), que o reparo do Wi-Fi lê sem passar por aqui. */
    private var ultima: Long
        get() = TvIdle.lastKeyAt
        set(v) { TvIdle.lastKeyAt = v }
    /** Última vez que se viu som tocando (0 = nunca). Atualizada pelo aviso de mudança de reprodução e em [verificar]. */
    @Volatile private var ultimaMidia = 0L
    private var app: Context? = null
    private var janela: View? = null
    private var textoAviso: TextView? = null
    private var restanteAviso = 0
    /** A tecla que cancelou o aviso: a "subida" dela também é engolida (senão o app da frente vê meia tecla). */
    private var engolirSubida = -1
    @Volatile var ultimoDesligamento = 0L; private set

    fun minutos(ctx: Context): Int = AutoOffSetting.minutes(ctx)

    fun definir(ctx: Context, min: Int): Boolean {
        if (min !in OPCOES) return false
        ctx.getSharedPreferences(Prefs.LAUNCHER, Context.MODE_PRIVATE).edit().putInt(CHAVE, min).apply()
        atividade()
        principal.post { reagendar() }
        Log.i(TAG, "desligar sozinha: ${if (min == 0) "nunca" else "$min min"}")
        return true
    }

    /** Já pediu os avisos ao sistema (uma vez por processo). */
    private val iniciado = java.util.concurrent.atomic.AtomicBoolean(false)

    /**
     * Liga o vigia. Idempotente. Os dois registros no sistema (tela acesa/apagada e reprodução de som) correm no fundo:
     * no reboot da v496019 o registerAudioPlaybackCallback sozinho segurou a thread da tela ~180 ms bem na hora da 1ª
     * fala da leitura do foco (11/12/2026). Os avisos chegam pela [principal] do mesmo jeito; só o [reagendar] volta
     * para a thread da tela, onde mora o resto do estado.
     */
    fun iniciar(ctx: Context) {
        if (!iniciado.compareAndSet(false, true)) return
        val a = ctx.applicationContext
        Fundo.rodar("auto-desligar-iniciar") {
            // Tela acendeu = alguém ligou a TV (ou o despertador): conta do zero. Apagou: some com o aviso.
            a.registerReceiver(object : BroadcastReceiver() {
                override fun onReceive(c: Context, i: Intent) {
                    if (i.action == Intent.ACTION_SCREEN_ON) atividade() else fecharAviso()
                    reagendar()
                }
            }, IntentFilter().apply { addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_SCREEN_OFF) }, null, principal)
            // Qualquer app começou ou parou de tocar: anota a hora. Assim, um filme que acabou há 5 min conta 5 min, e
            // não o tempo desde a última tecla. Custo: só grava a hora; o prazo é recalculado quando o vigia acorda.
            try {
                a.getSystemService(AudioManager::class.java).registerAudioPlaybackCallback(object : AudioManager.AudioPlaybackCallback() {
                    override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>?) {
                        ultimaMidia = SystemClock.elapsedRealtime()
                    }
                }, principal)
            } catch (e: Exception) { Log.w(TAG, "aviso de reprodução: ${e.safeSummary()}") }
            principal.post { app = a; reagendar() }
        }
    }

    /** Algum app está tocando som agora (Netflix, YouTube, o nosso player, TV ao vivo...). */
    private fun tocando(ctx: Context) = try { ctx.getSystemService(AudioManager::class.java).isMusicActive } catch (_: Exception) { false }

    /** O aviso de "vai desligar" está na tela agora. */
    fun avisoNaTela() = janela != null

    /** Há quanto tempo ninguém aperta tecla (controle, painel, MCP). O mesmo que [TvIdle.ms] (que o reparo do Wi-Fi usa). */
    fun semTeclaMs(): Long = TvIdle.ms()

    /** Até quando a TV não pode desligar sozinha (elapsedRealtime): a Sofy conferindo as telas (SofyScreenCheckTv). */
    @Volatile private var seguradaAte = 0L

    /** Segura o desligamento por [ms] (a tarefa que pediu solta antes com segurar(0)). */
    fun segurar(ms: Long) { seguradaAte = if (ms <= 0) 0L else SystemClock.elapsedRealtime() + ms }

    /** Alguém mexeu (tecla do controle ou do painel). Barato: só a hora. */
    fun atividade() {
        ultima = SystemClock.elapsedRealtime()
        if (janela != null) principal.post { fecharAviso(); reagendar() }
    }

    /**
     * Chamado pelo serviço de acessibilidade ANTES de qualquer outro tratamento de tecla. true = engolir a tecla:
     * com o aviso na tela, o botão que o cancela não deve chegar ao app (senão um OK pausaria o filme, por exemplo).
     */
    fun tecla(e: KeyEvent): Boolean {
        if (e.action == KeyEvent.ACTION_UP && e.keyCode == engolirSubida) { engolirSubida = -1; return true }
        val comAviso = janela != null
        atividade()
        if (comAviso && e.action == KeyEvent.ACTION_DOWN) { engolirSubida = e.keyCode; return true }
        return false
    }

    private val verificar = Runnable { verificar() }
    private val contar = Runnable { contar() }

    /** Muda a cada [reagendar]: a leitura do som que voltar depois disso é de uma conta velha. */
    private var rodada = 0

    private fun reagendar() {
        rodada++
        principal.removeCallbacks(verificar)
        val a = app ?: return
        val min = minutos(a)
        if (min == 0 || !telaAcesa(a)) return   // a tela acender chama reagendar() de novo
        val prazo = AutoDesligarRegra.prazo(ultima, ultimaMidia, min) - AVISO_S * 1000L
        principal.postDelayed(verificar, (prazo - SystemClock.elapsedRealtime()).coerceAtLeast(1000))
    }

    private fun verificar() {
        val a = app ?: return
        val min = minutos(a)
        if (min == 0 || !telaAcesa(a)) return
        val agora = SystemClock.elapsedRealtime()
        if (agora < seguradaAte) { principal.postDelayed(verificar, seguradaAte - agora + 1000); return }
        if (tocando(a)) ultimaMidia = agora   // filme ainda passando = TV em uso (até o teto, ver AutoDesligarRegra)
        val faltam = AutoDesligarRegra.prazo(ultima, ultimaMidia, min) - agora
        if (faltam > AVISO_S * 1000L + 1000) { reagendar(); return }   // alguém mexeu ou algo tocou enquanto dormíamos
        // Som para dormir com timer tocando: ele mesmo acaba (devagar) e a TV não é cortada no meio, nem acende o aviso
        // de madrugada. Sem timer, vale o teto de sempre. Depois que ele acaba, a conta volta (01/12/2026).
        // Reconfere a cada minuto (AutoDesligarRegra.seguraPeloRuido): parou antes do fim, a conta volta já.
        // O estado do som é um arquivo (e a lista de processos): lido no fundo, a decisão volta à thread da tela
        // (caça 03/12/2026). [rodada] descarta a resposta se alguém reagendou nesse meio-tempo.
        val minha = rodada
        Fundo.rodar("auto-desligar-som") {
            val ruido = runCatching { br.paulo.tvlauncher.listen.OuvirEstado.ler(a) }.getOrNull()
            principal.post { if (minha == rodada) depoisDoSom(a, ruido) }
        }
    }

    /** O resto de [verificar], com o estado do som já lido. Confere de novo o prazo: uma tecla pode ter chegado. */
    private fun depoisDoSom(a: Context, ruido: br.paulo.tvlauncher.listen.OuvirEstado.Estado?) {
        val min = minutos(a)
        if (min == 0 || !telaAcesa(a)) return
        val agora = SystemClock.elapsedRealtime()
        if (AutoDesligarRegra.prazo(ultima, ultimaMidia, min) - agora > AVISO_S * 1000L + 1000) { reagendar(); return }
        val segura = ruido?.let { AutoDesligarRegra.seguraPeloRuido(it.tipo, it.tocando, it.ate, agora) }
        if (segura != null) {
            ultimaMidia = agora   // tocando agora; o fim do timer não vira "mídia" no futuro
            principal.postDelayed(verificar, segura); return
        }
        val servico = TvAccessibility.service
        if (servico == null) {
            // Sem o serviço não vemos as teclas: desligar agora poderia ser no meio do uso. Tenta de novo mais tarde.
            Log.w(TAG, "serviço de acessibilidade desligado: não desligo a TV")
            principal.postDelayed(verificar, 10 * 60_000L); return
        }
        mostrarAviso(servico)
    }

    // ---------------------------------------------------------------- aviso na tela

    private fun mostrarAviso(servico: AccessibilityService) {
        if (janela != null) return
        restanteAviso = AVISO_S
        val dp = { v: Int -> TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), servico.resources.displayMetrics).toInt() }
        fun texto(sp: Float, cor: Int) = TextView(servico).apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, sp); setTextColor(cor); gravity = Gravity.CENTER }
        // Ideia 80 (14/11/2026): a pergunta em letra grande, para quem acordou no sofá ler a 3 m. A contagem fica abaixo,
        // em âmbar; a explicação por último. Fonte e tamanhos acima do Estilo.Leitura (é um aviso, não uma tela de ler).
        val pergunta = texto(42f, Color.WHITE).apply { text = servico.getString(R.string.ad_pergunta); typeface = Estilo.fonte(700) }
        val titulo = texto(30f, Estilo.ATENCAO).apply { typeface = Estilo.fonte(600); setPaddingRelative(0, dp(14), 0, 0) }
        textoAviso = titulo
        val caixa = LinearLayout(servico).apply {
            orientation = LinearLayout.VERTICAL
            setPaddingRelative(dp(64), dp(40), dp(64), dp(40))
            background = GradientDrawable().apply { cornerRadius = dp(br.paulo.tvlauncher.Estilo.RAIO).toFloat(); setColor(0xF0121212.toInt()) }
            addView(pergunta)
            addView(titulo)
            addView(texto(22f, 0xFFD0D7DE.toInt()).apply {
                text = servico.getString(R.string.ad_ninguem, Desligamento.duracaoTexto(((SystemClock.elapsedRealtime() - ultima) / 60_000L).toInt().coerceAtLeast(1)))   // tempo real sem tecla (no teto da mídia passa do escolhido)
                setLineSpacing(0f, 1.15f)
                setPaddingRelative(0, dp(16), 0, 0)
            })
        }
        val p = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            // Janela do serviço de acessibilidade: fica por cima de qualquer app, sem pedir permissão extra.
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            // Sem foco: as teclas continuam indo para o app; quem as vê primeiro é o serviço (ver [tecla]).
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.CENTER }
        try {
            servico.getSystemService(WindowManager::class.java).addView(caixa, p)
            janela = caixa
        } catch (e: Exception) {
            // Sem o aviso não desliga (a pessoa não teria como dizer "estou aqui"), mas tenta de novo: antes a contagem parava
            // aqui, e a TV só voltava a se desligar sozinha depois de alguém apertar um botão.
            Log.w(TAG, "aviso não abriu: ${e.safeSummary()}")
            principal.postDelayed(verificar, 10 * 60_000L); return
        }
        Log.i(TAG, "aviso: desliga em $AVISO_S s")
        contar()
    }

    private fun contar() {
        if (janela == null) return
        if (restanteAviso <= 0) {
            fecharAviso()
            // Ideia 80: pausa o que estiver tocando ANTES de apagar, para continuar dali amanhã (o nosso player também
            // guarda a posição ao sair; Netflix, YouTube etc. recebem a tecla PAUSE pela sessão de mídia).
            pausarMidia()
            val antes = ultima   // alguém apertou um botão nesse 1,5 s: não desliga
            principal.postDelayed({ if (ultima == antes && app?.let { telaAcesa(it) } == true) desligar() else reagendar() }, 1500)
            return
        }
        textoAviso?.text = txt(R.string.ad_vai_desligar, restanteAviso)
        restanteAviso--
        principal.postDelayed(contar, 1000)
    }

    private fun fecharAviso() {
        principal.removeCallbacks(contar)
        val j = janela ?: return
        janela = null; textoAviso = null
        try { j.context.getSystemService(WindowManager::class.java).removeView(j) } catch (_: Exception) {}   // limpeza: se já estava fechado/solto, não muda nada
    }

    // ---------------------------------------------------------------- desligar

    private fun telaAcesa(ctx: Context) = ctx.getSystemService(PowerManager::class.java).isInteractive

    /** Apaga a tela pelo 1º caminho que funcionar (ver o comentário do objeto). Público para o teste por adb. */
    fun desligar() {
        val a = app ?: return
        ultimoDesligamento = System.currentTimeMillis()
        // A Sofy aprende "dormiu vendo" (ideia 20): desligou sozinha de madrugada = ninguém mexeu no controle.
        runCatching { br.paulo.tvlauncher.observer.SofyBusTv.emit(a, br.paulo.tvlauncher.observer.SofyBus.Source.HOUSE, "auto_off", detail = minutos(a).toString()) }
        // 17/11/2026 (decisão do Paulo): a LG pareada desliga junto, primeiro, se estiver na entrada do Chromecast (a LG
        // ignora o standby do CEC; antes ela ficava acesa sem sinal). Em outra entrada, só o Chromecast apaga.
        val feito = java.util.concurrent.atomic.AtomicBoolean(false)
        Desligamento.lgPrimeiro(a, 0, Runnable { if (feito.compareAndSet(false, true)) apagarChromecast(a) })
    }

    private fun apagarChromecast(a: Context) {
        val caminhos = listOf<Pair<String, () -> Boolean>>(
            "acessibilidade" to {
                TvAccessibility.service?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN) == true
            },
            "Device Owner" to {
                try { a.getSystemService(DevicePolicyManager::class.java).lockNow(); true } catch (e: Exception) { false }
            },
            "shell" to {
                // Fora da thread da tela: o shell leva ~1 s.
                Fundo.rodar { TvShell.run(a, "input keyevent ${KeyEvent.KEYCODE_SLEEP}") }; true
            },
        )
        fun tentar(i: Int) {
            if (i >= caminhos.size || !telaAcesa(a)) return
            val (nome, fazer) = caminhos[i]
            val aceitou = try { fazer() } catch (e: Exception) { false }
            Log.i(TAG, "desligando pela $nome: ${if (aceitou) "pedido aceito" else "recusado"}")
            // Confere 3 s depois: se a tela continua acesa, tenta o próximo caminho.
            principal.postDelayed({ if (telaAcesa(a)) tentar(i + 1) else Log.i(TAG, "tela apagada pela $nome") }, if (aceitou) 3000 else 0)
        }
        tentar(0)
    }

    /**
     * Manda PAUSE à sessão de mídia ativa (o app que está tocando), como a tecla ⏸ do controle. Sem nada tocando,
     * ninguém recebe e nada acontece. Ao vivo também pausa (o nosso player tem a pausa curta), sem prejuízo.
     */
    private fun pausarMidia() {
        val a = app ?: return
        try {
            val am = a.getSystemService(android.media.AudioManager::class.java)
            val t = SystemClock.uptimeMillis()
            am.dispatchMediaKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE, 0))
            am.dispatchMediaKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PAUSE, 0))
            Log.i(TAG, "pausei a mídia antes de desligar")
        } catch (e: Exception) { Log.w(TAG, "pausar: ${e.safeSummary()}") }
    }

    /** Usado só pelo comando de teste por adb: mostra o aviso agora, como se o prazo tivesse vencido. */
    fun testarAviso() = principal.post {
        val s = TvAccessibility.service ?: return@post
        mostrarAviso(s)
    }
}
