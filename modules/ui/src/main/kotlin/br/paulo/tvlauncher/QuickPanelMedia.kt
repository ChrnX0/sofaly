package br.paulo.tvlauncher

import br.paulo.tvlauncher.image.Images
import br.paulo.tvlauncher.resources.R
import android.graphics.Outline
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import br.paulo.tvlauncher.home.IconeCard
import br.paulo.tvlauncher.listen.TocandoAgoraTv

/*
 * Cartão "Tocando agora" do painel rápido que saiu da PainelRapidoActivity (Refatoração G, fase 5, 08/12/2026): app,
 * título, tocar/pausar e próxima. As views continuam na activity; o ciclo de 3 s (medir) chama mostrarMidia.
 */


internal fun PainelRapidoActivity.midia(): View {
    imgMidiaApp = ImageView(this).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        clipToOutline = true
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) =
                outline.setRoundRect(0, 0, view.width, view.height, dp(Estilo.RAIO_PEQUENO).toFloat())
        }
    }
    txtMidiaApp = Estilo.texto(this, Estilo.Papel.LEGENDA).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
    txtMidiaTitulo = Estilo.texto(this, Estilo.Papel.CORPO).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
    val textos = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(txtMidiaApp)
        addView(txtMidiaTitulo)
    }
    iconeTocar = IconeCard(this, "pausar")
    val tocar = botaoRedondo(iconeTocar, getString(R.string.pr_tocar_pausar), PainelRapidoActivity.FOLGA_ANEL_DP) {
        fundo.execute { TocandoAgoraTv.controlar(applicationContext, "alternar") }
        ui.removeCallbacks(medir); ui.postDelayed(medir, 400)   // sem tirar o agendado, cada OK criava outro ciclo de 3 s
    }
    val proxima = botaoRedondo(IconeCard(this, "proxima"), getString(R.string.pr_proxima), PainelRapidoActivity.FOLGA_ANEL_DP) {
        fundo.execute { TocandoAgoraTv.controlar(applicationContext, "proxima") }
        ui.removeCallbacks(medir); ui.postDelayed(medir, 600)   // sem tirar o agendado, cada OK criava outro ciclo de 3 s
    }
    cartaoMidia = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        clipChildren = false
        visibility = View.GONE
        setPaddingRelative(dp(Estilo.E2 - 4), dp(Estilo.E2 - 4), dp(Estilo.E2 - 4), dp(Estilo.E2 - 4))
        background = Estilo.superficie(this@midia, false)
        addView(imgMidiaApp, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(Estilo.E2 - 4) })
        addView(textos, LinearLayout.LayoutParams(0, -2, 1f))
        // Área de 48 dp com o círculo de 34 dp no meio; o espaço visual entre os círculos fica como era (8 dp).
        val alvo = dp(PainelRapidoActivity.ALVO_DP)
        val folga = dp(PainelRapidoActivity.FOLGA_ANEL_DP)
        addView(tocar, LinearLayout.LayoutParams(alvo, alvo).apply { marginStart = dp(Estilo.E1) - folga })
        addView(proxima, LinearLayout.LayoutParams(alvo, alvo).apply { marginStart = dp(Estilo.E1) - 2 * folga; marginEnd = -folga })
    }
    return cartaoMidia
}

internal fun PainelRapidoActivity.mostrarMidia(m: org.json.JSONObject?) {
    if (m == null) { if (!cartaoMidia.hasFocus()) cartaoMidia.visibility = View.GONE; return }
    val tocando = m.optBoolean("tocando")
    val estadoMidia = getString(if (tocando) R.string.pr_tocando else R.string.pr_pausado)
    txtMidiaApp.text = m.optString("app") + QuickPanelSpeech.DOT + estadoMidia
    txtMidiaApp.contentDescription = QuickPanelSpeech.phrase(m.optString("app"), estadoMidia)
    val artista = m.optString("artista")
    txtMidiaTitulo.text = if (artista.isNotBlank()) "${m.optString("titulo")} — $artista" else m.optString("titulo")
    if (imgMidiaApp.tag != m.optString("pacote")) {
        imgMidiaApp.tag = m.optString("pacote")
        imgMidiaApp.setImageDrawable(try { Images.systemIcon("QuickPanelMedia", packageManager, m.optString("pacote")) } catch (_: Exception) { null })
    }
    val novo = if (tocando) "pausar" else "tocar"
    if (iconeTocar.tag != novo) {
        // O ícone é desenhado pelo tipo: troca a view inteira dentro do botão, mantendo a cor do foco.
        iconeTocar.tag = novo
        val pai = iconeTocar.parent as FrameLayout
        val focado = pai.isFocused
        pai.removeView(iconeTocar)
        iconeTocar = IconeCard(this, novo).also { it.tag = novo; it.definirCor(if (focado) Estilo.TEXTO_NO_FOCO else Estilo.TEXTO) }
        pai.addView(iconeTocar, FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER))
    }
    cartaoMidia.visibility = View.VISIBLE
}
