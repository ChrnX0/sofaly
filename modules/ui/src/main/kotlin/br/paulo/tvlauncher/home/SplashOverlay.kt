package br.paulo.tvlauncher.home

import android.app.Activity
import android.content.Context
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.os.Looper
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.Prefs
import br.paulo.tvlauncher.observer.ColdOpenDefer
import br.paulo.tvlauncher.observer.WakeTrace
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.settings.Fontes

/**
 * A abertura com a logo Sofaly (18/11/2026): uma camada por cima da HOME, no grafite das telas, com o nome e o slogan
 * no centro. Fica [SplashRules.HOLD_MS] e esmaece. Não pega foco: a HOME por baixo já está pronta, e qualquer tecla
 * tira a logo na hora ([dismiss], chamado pelo dispatchKeyEvent da MainActivity) e segue para a HOME normalmente.
 * Quando aparece: [SplashRules].
 *
 * Saída leve (14/12/2026). Porquê: na Sala (WakeTrace, acordar depois de 25 min) a tela ficou ocupada 1525 ms com a logo
 * contra 449 ms sem ela, e as travadas de 112-205 ms caíam todas na SAÍDA da logo (1,0-2,3 s), justo quando o esmaecer
 * aparece. Para quê: a HOME surgir lisa por trás da logo. Como: (1) `logo_leve`: o esmaecer não pede mais uma camada de
 * hardware do tamanho da tela (withLayer; com a GPU recém-solta pelo GpuTrim ela é alocada do zero) e aplica o alfa direto
 * no fundo e no texto ([Camada.hasOverlappingRendering] = false); (2) `logo_ocioso`: passado [SplashRules.HOLD_MS], o
 * esmaecer espera a thread da tela ficar livre (o onResume do acordar refaz a HOME por baixo), com teto
 * [OCIOSO_TETO_MS]: travada com a logo parada ninguém vê, no meio do esmaecer vê. A/B no mesmo APK:
 * `EXTRAS --es o abertura_ab --es desligar logo_leve,logo_ocioso` + REINICIAR (ColdOpenDefer); `EXTRAS --es o acordar`
 * mostra as marcas `logo_esmaece` e `logo_saiu`.
 */
object SplashOverlay {
    private const val TAG_VIEW = "sofaly_splash"

    /** Teto da espera pela thread livre antes de esmaecer (`logo_ocioso`): a logo nunca fica mais que isto a mais. */
    const val OCIOSO_TETO_MS = 700L

    /** A camada da logo. Sem sobreposição declarada, o alfa vai direto em cada desenho, sem buffer de tela cheia. */
    private class Camada(c: Context, private val leve: Boolean) : FrameLayout(c) {
        override fun hasOverlappingRendering(): Boolean = !leve
    }

    fun enabled(ctx: Context): Boolean =
        ctx.getSharedPreferences(Prefs.LAUNCHER, Context.MODE_PRIVATE).getBoolean(SplashRules.PREF, true)

    fun setEnabled(ctx: Context, on: Boolean) {
        ctx.getSharedPreferences(Prefs.LAUNCHER, Context.MODE_PRIVATE).edit().putBoolean(SplashRules.PREF, on).apply()
    }

    /** Põe a logo por cima da [a]. Já aberta: só recomeça a contagem. */
    fun show(a: Activity) {
        val root = a.window?.decorView as? ViewGroup ?: return
        root.findViewWithTag<View>(TAG_VIEW)?.let { root.removeView(it) }
        val layer = Camada(a, ColdOpenDefer.ligada("logo_leve")).apply {
            tag = TAG_VIEW
            background = Estilo.fundoTela(a)
            isClickable = false; isFocusable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
        val d = a.resources.displayMetrics.density
        val column = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        column.addView(SofalyWordmark(a, 96f * d), LinearLayout.LayoutParams(-2, -2))
        column.addView(TextView(a).apply {
            text = a.getString(R.string.brand_slogan)
            setTextColor(Estilo.TEXTO_2)
            typeface = Fontes.nunito(a, 400)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = (14 * d).toInt() })
        layer.addView(column, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        root.addView(layer, FrameLayout.LayoutParams(-1, -1))
        // Animações desligadas no Android ("Remover animações"): some de uma vez, sem esmaecer.
        val semAnim = runCatching {
            android.provider.Settings.Global.getFloat(a.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        }.getOrDefault(false)
        val fade = if (semAnim) 0L else SplashRules.FADE_MS
        layer.postDelayed({
            if (ColdOpenDefer.ligada("logo_ocioso")) quandoLivre(layer, OCIOSO_TETO_MS) { hide(layer, fade) } else hide(layer, fade)
        }, SplashRules.HOLD_MS)
    }

    /** Uma tecla durante a abertura: a logo sai rápido (a tecla segue para a HOME). */
    fun dismiss(a: Activity) {
        val root = a.window?.decorView as? ViewGroup ?: return
        root.findViewWithTag<View>(TAG_VIEW)?.let { hide(it, 150L) }
    }

    fun showing(a: Activity): Boolean = (a.window?.decorView as? ViewGroup)?.findViewWithTag<View>(TAG_VIEW) != null

    /** [bloco] uma vez: quando a fila da thread da tela esvaziar ou depois de [tetoMs], o que vier antes. */
    private fun quandoLivre(v: View, tetoMs: Long, bloco: () -> Unit) {
        var feito = false
        val uma = { if (!feito) { feito = true; bloco() } }
        Looper.myQueue().addIdleHandler { uma(); false }
        v.postDelayed({ uma() }, tetoMs)
    }

    private fun hide(v: View, fadeMs: Long) {
        if (v.parent !is ViewGroup) return
        if (v.getTag(R.id.brand_splash_leaving) == true) return
        v.setTag(R.id.brand_splash_leaving, true)
        WakeTrace.marcar("logo_esmaece")
        val sair = { (v.parent as? ViewGroup)?.removeView(v); WakeTrace.marcar("logo_saiu") }
        if (fadeMs <= 0L) { sair(); return }
        val anim = v.animate().alpha(0f).setDuration(fadeMs)
        if (v.hasOverlappingRendering()) anim.withLayer()   // sem `logo_leve`: o esmaecer de antes, numa camada de hardware
        anim.withEndAction { sair() }.start()
    }
}
