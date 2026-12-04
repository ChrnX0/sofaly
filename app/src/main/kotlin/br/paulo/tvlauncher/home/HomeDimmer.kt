package br.paulo.tvlauncher.home

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import br.paulo.tvlauncher.Prefs
import br.paulo.tvlauncher.alarm.AutoDesligar
import br.paulo.tvlauncher.privilege.PrivilegioDO

/**
 * A home que vai escurecendo no lugar do descanso de tela (Paulo, 28/11/2026). Regra em [HomeDimRule].
 * É o "esmaecer" de antes (o modo ambiente da cruz), agora em qualquer home (Fileiras também) e sem o descanso depois:
 * passados os minutos do ambiente (Configurações) sem tecla, somem os elementos da home, um véu escuro entra entre o fundo
 * e o relógio com data e clima no canto de baixo à direita, e o véu escurece devagar. A foto do fundo continua trocando.
 * Com a home na frente e o modo ligado, a janela segura a tela acesa (FLAG_KEEP_SCREEN_ON) para o descanso do Android não
 * entrar; quem apaga a TV continua sendo o "Desligar sozinha" ([AutoDesligar], também nas Configurações), que não depende
 * do descanso (o "dormir" do sistema fica desligado pelo PrivilegioDO). A 1ª tecla só acorda (volume passa direto).
 * Com um app na frente nada muda. Desligado ([on] = false): o ambiente da cruz e o descanso de tela de antes.
 */
class HomeDimmer(
    private val a: Activity,
    /** O fundo vivo da home: o véu entra logo acima dele; tudo o que está acima some. */
    private val fundo: () -> View?,
    /** O relógio do canto (hora, data, clima): o mesmo do ambiente da cruz. */
    private val relogio: () -> View,
    /** Minutos sem tecla até o esmaecer (os do ambiente nas Configurações). */
    private val inicioMs: () -> Long,
    /**
     * O descanso "igual à ilha" (Paulo, 02-03/12/2026, AC2 de padrão): a tela inteira com a ilha no jeito escolhido, no
     * lugar do [relogio] do canto. null = Clássico (fica o relógio). O par traz a view e quem a desliga ao acordar.
     * Antes a ilha só existia no descanso de tela do Android, que este modo (o padrão) nunca deixa entrar: na Sala o
     * jeito escolhido não aparecia nunca (03/12/2026).
     */
    private val ilha: () -> Pair<View, () -> Unit>? = { null },
) {
    companion object {
        const val KEY = "idle_mode"        // "dim" (padrão) | "saver" (descanso de tela)
        const val DIM = "dim"
        const val SAVER = "saver"
        private fun prefs(ctx: Context) = ctx.getSharedPreferences(Prefs.LAUNCHER, Context.MODE_PRIVATE)
        fun on(ctx: Context) = prefs(ctx).getString(KEY, DIM) != SAVER
        fun set(ctx: Context, dim: Boolean) = prefs(ctx).edit().putString(KEY, if (dim) DIM else SAVER).apply()
    }

    private val ui = Handler(Looper.getMainLooper())
    private var veu: View? = null
    private var hora: View? = null
    /** Desliga a ilha que está na tela (leituras e rodízio); null com o relógio do canto. */
    private var soltarIlha: (() -> Unit)? = null
    /** Feito uma vez só: ele se pendura no texto do clima da home (um ouvinte por relógio). */
    private var relogioFeito: View? = null
    /** Os elementos escondidos e a opacidade que cada um tinha (volta exatamente como estava). */
    private val escondidos = mutableMapOf<View, Float>()
    /** Os que o esmaecer deixou INVISIBLE (só esses voltam a VISIBLE ao acordar). */
    private val sumidos = mutableSetOf<View>()
    private var ultimaTecla = SystemClock.elapsedRealtime()
    private var engolir = -1
    private val passo = (2 * a.resources.displayMetrics.density).toInt().coerceAtLeast(1)
    private val tique = object : Runnable {
        override fun run() {
            // No modo "Descanso de tela" só um descanso pedido roda o tique; acordado, ele para (o Android cuida do resto).
            if (!on(a) && !pedido) { acordar(animar = true); return }
            conferir(); ui.postDelayed(this, HomeDimRule.TICK_MS)
        }
    }

    val ativo get() = veu != null

    fun resume() {
        ui.removeCallbacks(tique)
        acordar(animar = false)
        ultimaTecla = SystemClock.elapsedRealtime()
        if (!on(a)) { a.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); return }
        a.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        ui.postDelayed(tique, HomeDimRule.TICK_MS)
    }

    fun pause() {
        ui.removeCallbacks(tique)
        pedido = false
        a.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        acordar(animar = false)
    }

    /** Antes de tudo no dispatchKeyEvent. Devolve true quando a tecla foi só para acordar. */
    fun key(e: KeyEvent): Boolean {
        val volume = e.keyCode == KeyEvent.KEYCODE_VOLUME_UP || e.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || e.keyCode == KeyEvent.KEYCODE_VOLUME_MUTE
        if (e.keyCode == engolir) { if (e.action == KeyEvent.ACTION_UP) engolir = -1; return true }
        // Volume não desfaz o descanso pedido (baixar o ruído no escuro é o uso normal); as outras teclas acordam.
        if (e.action == KeyEvent.ACTION_DOWN) { if (!volume || !pedido) ultimaTecla = SystemClock.elapsedRealtime(); if (!volume) pedido = false }
        if (ativo && !volume && e.action == KeyEvent.ACTION_DOWN) { engolir = e.keyCode; acordar(animar = true); return true }
        return false
    }

    /**
     * O descanso foi pedido (Voltar duas vezes na HOME sem shell, "Descansar a tela" do ruído para dormir): escurece já,
     * e o som tocando não o desfaz (o ruído toca a noite toda). A 1ª tecla acorda e volta ao normal. false = não deu
     * (modo desligado ou a home não está montada).
     * [forcar] = pedido explícito mesmo no modo "Descanso de tela" (sem shell não há como chamar o do Android): o mesmo
     * descanso do tempo 1, com a ilha, e o tique só enquanto ele durar (coordenador, 04/12/2026).
     */
    fun descansarAgora(forcar: Boolean = false): Boolean {
        if (!on(a) && !forcar) return false
        pedido = true
        ultimaTecla = SystemClock.elapsedRealtime() - inicioMs()
        conferir()
        if (!on(a) && ativo) { ui.removeCallbacks(tique); ui.postDelayed(tique, HomeDimRule.TICK_MS) }
        return ativo
    }
    private var pedido = false

    /** HOME (vem pela acessibilidade, não passa por [key]): desfaz o descanso pedido e acorda a home. */
    fun acordarPedido() {
        pedido = false
        ultimaTecla = SystemClock.elapsedRealtime()
        acordar(animar = true)
    }

    private fun parado(): Long {
        // Pedido: conta só desde o pedido (sem o som e sem as teclas da acessibilidade, que viram o próprio pedido).
        if (pedido) return SystemClock.elapsedRealtime() - ultimaTecla
        if (runCatching { a.getSystemService(AudioManager::class.java).isMusicActive }.getOrDefault(false)) {
            ultimaTecla = SystemClock.elapsedRealtime(); return 0L
        }
        // As teclas que só a acessibilidade vê (e o painel no navegador) também contam.
        return minOf(SystemClock.elapsedRealtime() - ultimaTecla, AutoDesligar.semTeclaMs())
    }

    private fun conferir() {
        val p = parado()
        val inicio = inicioMs()
        val rampa = HomeDimRule.rampa(inicio, AutoDesligar.minutos(a) * 60_000L)
        val alvo = HomeDimRule.alpha(p, inicio, rampa)
        if (alvo == 0f) { if (ativo) acordar(animar = true); return }
        if (!ativo && !entrar()) return
        val primeira = (veu?.alpha ?: 0f) == 0f
        // Só a entrada é animada. Depois o véu sobe uns 0,3% a cada 10 s: animar isso por 2 s pedia 60 quadros de tela
        // inteira para uma mudança que o olho não vê (Sala, 29/11/2026: ~13 quadros/s com a home escurecida). Agora é um
        // quadro por tique.
        veu?.let { v -> if (primeira) v.animate().alpha(alvo).setDuration(FADE_MS).start() else { v.animate().cancel(); v.alpha = alvo } }
        registrar(alvo, p, inicio, rampa)
        hora?.let { h ->
            // A ilha fica inteira até a TV desligar: quem esmaece é o papel de parede (Paulo, 03/12/2026). O relógio do
            // canto (Clássico) apaga junto, como antes.
            val ah = if (soltarIlha != null) 1f else HomeDimRule.relogio(p, inicio, rampa)
            if (primeira) h.animate().alpha(ah).setDuration(FADE_MS).start() else { h.animate().cancel(); h.alpha = ah }
            val (x, y) = HomeDimRule.shift(p, inicio)
            h.translationX = (x * passo).toFloat(); h.translationY = (y * passo).toFloat()
        }
    }

    /**
     * Uma linha no log a cada degrau de 5% do véu (TvLauncher.Descanso): prova pelo `logcat -d -s TvLauncher.Descanso`
     * que o papel de parede foi escurecendo até a TV desligar, sem precisar de foto da tela (checklist, 04/12/2026).
     * São ~11 linhas por descanso; o tique de 10 s não escreve nada entre um degrau e outro.
     */
    private var degrauLog = -1
    private fun registrar(alvo: Float, parado: Long, inicio: Long, rampa: Long) {
        val degrau = (alvo * 20).toInt()
        if (degrau == degrauLog) return
        degrauLog = degrau
        android.util.Log.i("TvLauncher.Descanso", "veu=${"%.2f".format(java.util.Locale.ROOT, alvo)} parado=${parado / 1000}s " +
            "inicio=${inicio / 1000}s rampa=${rampa / 1000}s ilha=${soltarIlha != null}")
    }

    private fun entrar(): Boolean {
        val f = fundo() ?: return false
        val tela = f.parent as? ViewGroup ?: return false
        val i = tela.indexOfChild(f)
        for (k in i + 1 until tela.childCount) {
            val v = tela.getChildAt(k)
            escondidos[v] = v.alpha
            // Depois de sumir, fica INVISIBLE de verdade: com alpha 0 a view continua "à vista" para ela mesma, e o texto
            // que anda e os ícones que mexem da Barra única seguiam pedindo quadro atrás do véu a noite toda (Sala, 29/11/2026).
            v.animate().alpha(0f).setDuration(FADE_MS).withEndAction { if (v in escondidos && v.visibility == View.VISIBLE) {
                v.visibility = View.INVISIBLE; sumidos += v } }.start()
        }
        val margem = (40 * a.resources.displayMetrics.density).toInt()
        veu = View(a).apply {
            setBackgroundColor(Color.BLACK); alpha = 0f
            // Uma cor só, nada sobreposto: o alpha vai direto na tinta. Sem isto, cada quadro com o véu no meio do caminho
            // abria uma camada fora da tela de 1920x1080 ("alpha caused saveLayer", perfetto da Sala 01/12/2026, #714), e
            // a HOME escurecida da madrugada é onde o SLOW_HOME mais aparece.
            forceHasOverlappingRendering(false)
            isFocusable = false; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            tela.addView(this, i + 1, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        val il = runCatching { ilha() }.getOrNull()
        if (il != null) {
            soltarIlha = il.second
            hora = il.first.apply {
                alpha = 0f
                tela.addView(this, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            }
            return true
        }
        hora = (relogioFeito ?: relogio().also { relogioFeito = it }).apply {
            animate().cancel(); (parent as? ViewGroup)?.removeView(this)
            alpha = 0f; translationX = 0f; translationY = 0f
            tela.addView(this, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.START).apply { marginStart = (Grade.MARGEM * a.resources.displayMetrics.density).toInt(); bottomMargin = margem })
        }
        return true
    }

    private fun acordar(animar: Boolean) {
        val v = veu ?: return
        android.util.Log.i("TvLauncher.Descanso", "acordou veu=${"%.2f".format(java.util.Locale.ROOT, v.alpha)}")
        degrauLog = -1
        val h = hora
        veu = null; hora = null
        soltarIlha?.invoke(); soltarIlha = null
        val d = if (animar) VOLTA_MS else 0L
        escondidos.forEach { (view, alfa) ->
            view.animate().cancel()
            if (view in sumidos && view.visibility == View.INVISIBLE) view.visibility = View.VISIBLE
            view.animate().alpha(alfa).setDuration(d).start()
        }
        escondidos.clear(); sumidos.clear()
        for (x in listOfNotNull(v, h)) {
            x.animate().cancel()
            x.animate().alpha(0f).setDuration(d).withEndAction { (x.parent as? ViewGroup)?.removeView(x) }.start()
        }
    }
}

private const val FADE_MS = 1000L
private const val VOLTA_MS = 250L
