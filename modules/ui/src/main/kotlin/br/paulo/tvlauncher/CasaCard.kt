package br.paulo.tvlauncher

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import br.paulo.tvlauncher.home.IconeCard
import br.paulo.tvlauncher.resources.R

// Peças da tela Casa (CasaActivity): o cartão de cada aparelho, a barra de brilho dele e o ícone do estado vazio.
// Saíram de CasaActivity.kt na fase 5 da refatoração G, sem mudar o desenho.

/**
 * Cartão da grade: círculo com o ícone no alto, nome (2 linhas no máximo), o estado e, na luz acesa com brilho,
 * uma barra fina. Repouso = superfície do sistema; foco = branco que cresce 5%; ligado = verde-água.
 */
internal class CasaCartao(private val a: CasaActivity, tipoIcone: String, nome: String) {
    var ligado = false
    var indisponivel = false
    var ajustando = false
    private val icone = IconeCard(a, tipoIcone)
    private val circulo = FrameLayout(a).apply {
        addView(icone, FrameLayout.LayoutParams(a.dp(18), a.dp(18), Gravity.CENTER))
    }
    private val nomeTv = Estilo.texto(a, Estilo.Papel.CORPO, nome).apply {
        textSize = 18f; maxLines = 2; ellipsize = TextUtils.TruncateAt.END; includeFontPadding = false
    }
    private val estadoTv = Estilo.texto(a, Estilo.Papel.LEGENDA, "").apply {
        textSize = Estilo.Papel.LEGENDA.sp; typeface = Estilo.fonte(500); maxLines = 2; ellipsize = TextUtils.TruncateAt.END; includeFontPadding = false   // 2 linhas: "23° · ambiente 26,5°" a 130%
    }
    private val barra = BarraBrilho(a)
    val casca = LinearLayout(a).apply {
        orientation = LinearLayout.VERTICAL
        isFocusable = true; isClickable = true
        setPaddingRelative(a.dp(14), a.dp(12), a.dp(12), a.dp(10))
        addView(circulo, LinearLayout.LayoutParams(a.dp(34), a.dp(34)))
        addView(View(a), LinearLayout.LayoutParams(0, 0, 1f))   // empurra o texto para baixo
        addView(nomeTv)
        addView(estadoTv, LinearLayout.LayoutParams(-2, -2).apply { topMargin = a.dp(3) })
        addView(barra, LinearLayout.LayoutParams(-1, a.dp(3)).apply { topMargin = a.dp(6) })
        // Nome no nó do cartão (aparelho e estado, "Luz do teto, Ligado · 75%"), lido na hora: o estado muda sem
        // refazer o cartão (árvore de acessibilidade da Sala, 03/12/2026: os cartões vinham vazios).
        Estilo.nomePelosTextos(this)
    }

    fun mostrar(estado: String, liga: Boolean, brilho: Int?, indisponivel: Boolean) {
        estadoTv.text = estado
        ligado = liga
        this.indisponivel = indisponivel
        barra.pct = brilho
        pintar()
    }

    fun mostrarAjuste(pct: Int, comCor: Boolean = false) {
        ajustando = true
        ligado = pct > 0
        estadoTv.text = a.getString(if (comCor) R.string.casa_brilho_ajuste_cor else R.string.casa_brilho_ajuste, pct)
        barra.pct = pct
        pintar()
    }

    /** Ideia 51: texto livre no lugar do estado (temperatura do ar-condicionado em ajuste). */
    fun mostrarTexto(texto: String) {
        ajustando = true
        estadoTv.text = texto
        barra.pct = null
        pintar()
    }

    /** Ideia 50: o tom escolhido com ▲ ▼ no lugar do estado ("Luz quente · ▲ ▼"). */
    fun mostrarTom(nome: String, pct: Int) {
        ajustando = true
        ligado = true
        estadoTv.text = a.getString(R.string.casa_cor_ajuste, nome)
        barra.pct = pct
        pintar()
    }

    fun pintar() {
        val foco = casca.isFocused
        // Indisponível fica apagado, mas não com foco: o cartão branco a 50% virava cinza e parecia defeito.
        casca.alpha = if (indisponivel && !foco) 0.5f else 1f
        casca.background = Estilo.superficie(a, foco)
        nomeTv.setTextColor(if (foco) Estilo.TEXTO_NO_FOCO else Estilo.TEXTO)
        nomeTv.typeface = Estilo.fonte(if (foco) 600 else 500)
        circulo.background = Estilo.fundo(a, when {
            ligado && foco -> Estilo.ACENTO_NO_FOCO
            ligado -> Estilo.ACENTO
            foco -> 0x14121212
            else -> Estilo.SUPERFICIE_ALTA
        }, Estilo.RAIO)
        icone.definirCor(when {
            ligado && foco -> Estilo.FOCO
            ligado || foco -> Estilo.TEXTO_NO_FOCO
            else -> Estilo.corEmRepouso(icone.tipo, Estilo.TEXTO)   // tema do sistema (28/11/2026)
        })
        estadoTv.setTextColor(when {
            ligado && foco -> Estilo.ACENTO_NO_FOCO
            ligado -> Estilo.ACENTO
            foco -> Estilo.TEXTO_NO_FOCO_2
            else -> Estilo.TEXTO_3
        })
        barra.foco = foco
        barra.visibility = if (barra.pct != null || ajustando) View.VISIBLE else View.INVISIBLE
        barra.invalidate()
        val escala = if (foco) (if (ajustando) CasaActivity.ESCALA_AJUSTE else CasaActivity.ESCALA) else 1f
        casca.animate().scaleX(escala).scaleY(escala).setDuration(Estilo.FOCO_MS).start()
    }
}

/** Barra fina de brilho: trilho apagado e a parte acesa no acento (no cartão branco, acento escuro). */
private class BarraBrilho(ctx: Context) : View(ctx) {
    var pct: Int? = null
    var foco = false
    private val tinta = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat(); val r = h / 2
        tinta.color = if (foco) 0x22121212 else 0x26FFFFFF
        c.drawRoundRect(0f, 0f, w, h, r, r, tinta)
        val p = (pct ?: 0).coerceIn(0, 100)
        if (p > 0) {
            tinta.color = if (foco) Estilo.ACENTO_NO_FOCO else Estilo.ACENTO
            c.drawRoundRect(0f, 0f, maxOf(h, w * p / 100f), h, r, r, tinta)
        }
    }
}

/** Ícone de dentro do [Estilo.estadoVazio], que pede um Drawable: o mesmo desenho do IconeCard. */
internal class IconeCardDrawable(ctx: Context, tipo: String) : android.graphics.drawable.Drawable() {
    private val v = IconeCard(ctx, tipo)
    override fun draw(c: Canvas) {
        v.layout(0, 0, bounds.width(), bounds.height())
        c.save(); c.translate(bounds.left.toFloat(), bounds.top.toFloat()); v.draw(c); c.restore()
    }
    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(cf: android.graphics.ColorFilter?) {}
    @Deprecated("Deprecated in Java") override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
}
