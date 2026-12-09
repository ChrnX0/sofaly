package br.paulo.tvlauncher

import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import br.paulo.tvlauncher.home.CrossMeasures
import br.paulo.tvlauncher.listen.Transcricao
import br.paulo.tvlauncher.resources.R

// O "Texto da fala" do player de podcast (21/11/2026), tirado de PodcastPlayerActivity.kt (refatoração G, fase 5):
// abrir e fechar o palco, desenhar a frase de agora, as teclas com ele aberto e o resumo da Sofy. O estado do palco
// e a busca na fala ficam na tela.

internal fun PodcastPlayerActivity.abrirPalco() {
    val p = palco ?: FrameLayout(this).apply {
        background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xF5121212.toInt(), 0xFA0E0E0D.toInt()))
        val col = LinearLayout(this@PodcastPlayerActivity).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL }
        val topo = texto(18f, Estilo.TEXTO_2, forte = true).apply { tag = "topo" }
        col.addView(topo, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dpi(26) })
        linhasPalco.clear()
        // 0 = anterior, 1 = agora, 2 e 3 = próximas.
        for (i in 0..3) {
            val tv = texto(if (i == 1) 38f else 26f, if (i == 1) Estilo.TEXTO else CrossMeasures.COR_SUB, forte = i == 1, linhas = if (i == 1) 3 else 2)
                .apply { alpha = if (i == 1) 1f else if (i == 0) 0.4f else 0.6f; setLineSpacing(dp(4f), 1f) }
            linhasPalco += tv
            col.addView(tv, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dpi(if (i == 1 || i == 2) 22 else 12) })
        }
        addView(col, FrameLayout.LayoutParams(dpi(960 - 2 * PodcastPlayerActivity.MARGEM - 60), -1).apply { marginStart = dpi(PodcastPlayerActivity.MARGEM) })
        val pe = texto(PodcastPlayerActivity.FONTE_INFO, CrossMeasures.COR_SUB).apply { tag = "pe" }
        addView(pe, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START).apply { marginStart = dpi(PodcastPlayerActivity.MARGEM); bottomMargin = dpi(28) })
        (window.decorView.findViewById<ViewGroup>(android.R.id.content)).addView(this, FrameLayout.LayoutParams(-1, -1))
        palco = this
    }
    achados = emptyList(); noAchado = -1; palcoVisto = -2
    p.visibility = View.VISIBLE; p.alpha = 0f; p.animate().alpha(1f).setDuration(br.paulo.tvlauncher.DesignTokens.MS_FAST).start()
    desenharPalco()
    ui.removeCallbacks(relogio); ui.post(relogio)
}

internal fun PodcastPlayerActivity.fecharPalco() {
    val p = palco ?: return
    p.animate().alpha(0f).setDuration(br.paulo.tvlauncher.DesignTokens.MS_QUICK).withEndAction { p.visibility = View.GONE }.start()
    p.visibility = View.GONE
    // Fechar o texto sempre fala o botão de novo: com o texto ainda sendo gerado a raiz guardava a fala do botão, e o
    // desenharFoco (que só fala quando a fala muda) ficava mudo ao fechar.
    raizFoco?.contentDescription = null
    desenharFoco(true)
}

internal fun PodcastPlayerActivity.desenharPalco() {
    val p = palco ?: return
    val s = OuvirServico.instancia ?: return
    val l = s.texto
    val pos = s.posicaoMs
    if (l.isEmpty() && !s.textoGerando) { fecharPalco(); return }
    // Gerando na nuvem e a parte de agora ainda não chegou (ou o texto todo): "Gerando o texto…" no lugar da frase.
    val longe = l.isEmpty() || Transcricao.atual(l, pos).let { k -> k < 0 || pos - l[k].fimMs > 15_000 }
    if (longe && s.textoGerando) {
        if (palcoVisto != -3) {
            palcoVisto = -3
            linhasPalco.forEachIndexed { k, tv -> tv.text = if (k == 1) getString(R.string.tx_gerando_det) else "" }
            p.findViewWithTag<TextView>("topo")?.text = (getString(R.string.tx_titulo) + " · " + (ep?.podcast ?: ""))
        }
        return
    }
    if (l.isEmpty()) { fecharPalco(); return }
    val i = Transcricao.atual(l, pos)
    p.findViewWithTag<TextView>("topo")?.text = (getString(R.string.tx_titulo) + " · " + (ep?.podcast ?: ""))
    p.findViewWithTag<TextView>("pe")?.text = if (achados.isNotEmpty()) "${noAchado + 1} / ${achados.size}" else ""   // sem as teclas: Paulo, 26/11/2026: "essas dicas são absolutamente idiotas. remove de tudo" (as teclas ficam em Configurações > Ajuda)
    if (i == palcoVisto) return
    palcoVisto = i
    fun frase(k: Int): String = l.getOrNull(k)?.let { x -> if (x.quem.isNotEmpty() && (k == 0 || l[k - 1].quem != x.quem)) x.quem + ": " + x.texto else x.texto }.orEmpty()
    linhasPalco.getOrNull(0)?.text = frase(i - 1)
    linhasPalco.getOrNull(1)?.let { tv -> tv.text = if (i < 0) "…" else frase(i); tv.translationY = dp(10f); tv.animate().translationY(0f).setDuration(br.paulo.tvlauncher.DesignTokens.MS_QUICK).start() }
    linhasPalco.getOrNull(2)?.text = frase(i + 1)
    linhasPalco.getOrNull(3)?.text = frase(i + 2)
    val raiz = window.decorView.findFocus()
    raiz?.contentDescription = linhasPalco.getOrNull(1)?.text
}

/** Teclas com o texto da fala aberto. true = tratada. */
internal fun PodcastPlayerActivity.teclaNoPalco(e: KeyEvent): Boolean {
    val s = OuvirServico.instancia ?: return false
    val l = s.texto
    when (e.keyCode) {
        KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
            if (e.repeatCount == 0) fecharPalco(); return true
        }
        KeyEvent.KEYCODE_DPAD_UP -> { if (e.repeatCount == 0) mostrarResumo(); return true }
        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
            val frente = e.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
            val alvo = if (achados.isNotEmpty()) {
                noAchado = (noAchado + if (frente) 1 else -1).coerceIn(0, achados.size - 1); achados[noAchado]
            } else (Transcricao.atual(l, s.posicaoMs) + if (frente) 1 else -1).coerceIn(0, maxOf(0, l.size - 1))
            l.getOrNull(alvo)?.let { s.irPara(it.inicioMs) }
            palcoVisto = -2; desenharPalco(); atualizarTempo(); return true
        }
        KeyEvent.KEYCODE_DPAD_DOWN -> { if (e.repeatCount == 0) buscarNaFala(); return true }
    }
    return false
}

/**
 * ▲ no texto da fala: o resumo da Sofy (3 a 5 frases) do que já há de texto, e de quebra as propagandas, que o player
 * passa a pular. Uma chamada ao servidor por episódio, só quando alguém pede (cota grátis).
 */
internal fun PodcastPlayerActivity.mostrarResumo() {
    val s = OuvirServico.instancia ?: return
    if (s.texto.isEmpty()) return
    if (s.resumo.isEmpty()) AvisoTv.rapido(this, getString(R.string.tx_resumo), getString(R.string.tx_resumindo), 4)
    s.pedirResumo { erro ->
        if (isDestroyed) return@pedirResumo
        val r = OuvirServico.instancia?.resumo.orEmpty()
        when {
            r.isNotEmpty() -> CaixaTv(this).setTitle(getString(R.string.tx_resumo_de, ep?.ep?.titulo.orEmpty()))
                .setView(texto(24f, Estilo.TEXTO, linhas = 12).apply { text = r; setPaddingRelative(dpi(24), dpi(8), dpi(24), dpi(8)); setLineSpacing(dp(4f), 1f) })
                .setPositiveButton(android.R.string.ok, null).create().show()
            erro == "cota" -> AvisoTv.rapido(this, getString(R.string.tx_resumo), getString(R.string.tx_cota_det), 6)
            else -> AvisoTv.rapido(this, getString(R.string.tx_resumo), getString(R.string.tx_resumo_falhou), 5)
        }
    }
}
