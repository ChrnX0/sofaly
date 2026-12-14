package br.paulo.tvlauncher.home

import android.app.Activity
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout

/**
 * O que o esmaecer da home ([HomeDimmer]) muda na tela: some com os elementos acima do fundo, põe o véu escuro e o
 * relógio do canto (ou a ilha do descanso), escurece um degrau a cada tique e devolve tudo como estava ao acordar.
 * Quando escurecer e quando acordar (tecla, som, pedido) ficam no [HomeDimmer]. Saiu dele em 14/12/2026 sem mudar nada.
 */
internal class HomeDimScene(
    private val a: Activity,
    private val fundo: () -> View?,
    private val relogio: () -> View,
    private val ilha: () -> Pair<View, () -> Unit>?,
) {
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
    private val passo = (2 * a.resources.displayMetrics.density).toInt().coerceAtLeast(1)

    val ativo get() = veu != null

    /** Um tique com a home escurecida: o véu vai a [alvo] e o relógio (ou a ilha) acompanha e anda um pouco. */
    fun escurecer(alvo: Float, p: Long, inicio: Long, rampa: Long) {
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

    fun entrar(): Boolean {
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

    fun acordar(animar: Boolean) {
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
