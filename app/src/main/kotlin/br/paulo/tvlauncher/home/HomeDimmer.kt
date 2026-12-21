package br.paulo.tvlauncher.home

import android.app.Activity
import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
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
    /** O que muda na tela: os elementos que somem, o véu e o relógio ou a ilha ([HomeDimScene]). */
    private val cena = HomeDimScene(a, fundo, relogio, ilha)
    private var ultimaTecla = SystemClock.elapsedRealtime()
    private var engolir = -1
    private val tique = object : Runnable {
        override fun run() {
            // No modo "Descanso de tela" só um descanso pedido roda o tique; acordado, ele para (o Android cuida do resto).
            if (!on(a) && !pedido) { acordar(animar = true); return }
            conferir(); ui.postDelayed(this, HomeDimRule.TICK_MS)
        }
    }

    val ativo get() = cena.ativo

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
        if (!ativo && !cena.entrar()) return
        cena.escurecer(alvo, p, inicio, rampa)
    }

    private fun acordar(animar: Boolean) = cena.acordar(animar)
}

