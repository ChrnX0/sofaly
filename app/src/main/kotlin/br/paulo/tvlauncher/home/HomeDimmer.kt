package br.paulo.tvlauncher.home

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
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
 * Com a home na frente e o modo ligado, a janela segura a tela acesa (FLAG_KEEP_SCREEN_ON): o Android não escurece nem chama o
 * descanso. Passado o tempo do descanso sem tecla, um véu preto por cima de tudo sobe devagar; a home por baixo continua viva
 * (hora, foto que troca). A 1ª tecla só acorda (volume passa direto). Quem apaga a TV de verdade continua sendo o
 * "Desligar sozinha" ([AutoDesligar]), que não depende do descanso. Com um app na frente nada muda.
 * Desligado ([on] = false) volta o descanso de tela de antes (SleepingHome).
 */
class HomeDimmer(private val a: Activity) {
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
    private var ultimaTecla = SystemClock.elapsedRealtime()
    private var engolir = -1
    private var fundoAntes: android.graphics.drawable.Drawable? = null
    private val passo = (2 * a.resources.displayMetrics.density).toInt().coerceAtLeast(1)
    private val tique = object : Runnable {
        override fun run() { conferir(); ui.postDelayed(this, HomeDimRule.TICK_MS) }
    }

    private val escuro get() = (veu?.alpha ?: 0f) > 0.01f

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
        a.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        acordar(animar = false)
    }

    /** Antes de tudo no dispatchKeyEvent. Devolve true quando a tecla foi só para acordar. */
    fun key(e: KeyEvent): Boolean {
        val volume = e.keyCode == KeyEvent.KEYCODE_VOLUME_UP || e.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || e.keyCode == KeyEvent.KEYCODE_VOLUME_MUTE
        if (e.keyCode == engolir) { if (e.action == KeyEvent.ACTION_UP) engolir = -1; return true }
        if (e.action == KeyEvent.ACTION_DOWN) ultimaTecla = SystemClock.elapsedRealtime()
        if (escuro && !volume && e.action == KeyEvent.ACTION_DOWN) { engolir = e.keyCode; acordar(animar = true); return true }
        return false
    }

    private fun parado(): Long {
        if (runCatching { a.getSystemService(AudioManager::class.java).isMusicActive }.getOrDefault(false)) {
            ultimaTecla = SystemClock.elapsedRealtime(); return 0L
        }
        // As teclas que só a acessibilidade vê (e o painel no navegador) também contam.
        return minOf(SystemClock.elapsedRealtime() - ultimaTecla, AutoDesligar.semTeclaMs())
    }

    private fun conferir() {
        val p = parado()
        val inicio = PrivilegioDO.tempoDescanso(a).toLong()
        val alvo = HomeDimRule.alpha(p, inicio)
        if (alvo == 0f) { if (escuro) acordar(animar = true); return }
        val v = veu ?: montarVeu()
        v.animate().alpha(alvo).setDuration(if (v.alpha == 0f) 1000L else 2000L).start()
        val (x, y) = HomeDimRule.shift(p, inicio)
        a.findViewById<View>(android.R.id.content)?.apply { translationX = (x * passo).toFloat(); translationY = (y * passo).toFloat() }
    }

    private fun montarVeu(): View {
        val decor = a.window.decorView as ViewGroup
        // O deslocamento abre uma fresta de 2 dp na borda: preta enquanto o véu está lá.
        fundoAntes = decor.background
        decor.setBackgroundColor(Color.BLACK)
        return View(a).apply {
            setBackgroundColor(Color.BLACK); alpha = 0f
            isFocusable = false; isClickable = false; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            decor.addView(this, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            veu = this
        }
    }

    private fun acordar(animar: Boolean) {
        val v = veu ?: return
        a.findViewById<View>(android.R.id.content)?.apply { translationX = 0f; translationY = 0f }
        val tirar = {
            (v.parent as? ViewGroup)?.removeView(v)
            if (veu === v) veu = null
            (a.window.decorView).background = fundoAntes
        }
        v.animate().cancel()
        if (animar) v.animate().alpha(0f).setDuration(250L).withEndAction(tirar).start() else tirar()
    }
}
