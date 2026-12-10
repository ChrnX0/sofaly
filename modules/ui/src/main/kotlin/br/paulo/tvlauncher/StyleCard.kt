package br.paulo.tvlauncher

import android.content.Context
import android.graphics.drawable.Drawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import br.paulo.tvlauncher.Estilo.Papel

/**
 * Os CARTÕES e ícones do [Estilo]: a pílula, o cartão das Fileiras, a cor de cada ícone no tema e o nome que não parte palavra, em arquivo próprio (Refatoração G, 10/12/2026: Estilo.kt tinha 1131 linhas,
 * dividido por assunto). O corpo veio sem mudar uma letra, dentro de `with(Estilo)`, para continuar enxergando as cores,
 * letras e medidas do Estilo pelos mesmos nomes (o mesmo jeito do [StyleList] e do [StyleDialog]). Quem chama continua
 * chamando `Estilo.<função>`: no Estilo cada uma só repassa para cá, com os mesmos padrões.
 */
object StyleCard {
    fun pilula(ctx: Context, icone: Drawable? = null, focavel: Boolean = true, vidro: Boolean = true): LinearLayout = with(Estilo) {
            LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            // Caixa compacta com o conteúdo no centro (Paulo, 26/11/2026: as pílulas esticadas "dão uma sensação ruim").
            gravity = Gravity.CENTER
            setPaddingRelative(dp(ctx, 14), 0, dp(ctx, 14), 0)
            minimumHeight = dp(ctx, 40)
            comoBotao(this)
            if (icone != null) addView(ImageView(ctx).apply { setImageDrawable(icone) },
                LinearLayout.LayoutParams(dp(ctx, 20), dp(ctx, 20)).apply { marginEnd = dp(ctx, 8) })
            val normal = if (vidro) caixa(ctx) else null
            background = normal
            if (focavel) {
                isFocusable = true
                isClickable = true
                setOnFocusChangeListener { v, foco ->
                    v.background = if (foco) fundoFocado(ctx, RAIO, normal) else normal
                    tingir(v as ViewGroup, if (foco) (if (focoEscurece(ctx)) TEXTO_NO_FOCO else TEXTO) else null,
                        if (foco) corIconeNoFoco(ctx) else null)
                    v.animate().scaleX(if (foco) ESCALA_LINHA else 1f).scaleY(if (foco) ESCALA_LINHA else 1f)
                        .setDuration(FOCO_MS).setInterpolator(desacelera).start()
                }
            }
        }
    }

    fun pedacosSemQuebra(t: String, local: java.util.Locale): List<String> {
        with(Estilo) {
            val bi = java.text.BreakIterator.getLineInstance(local).apply { setText(t) }
            val out = ArrayList<String>()
            var ini = bi.first()
            var fim = bi.next()
            while (fim != java.text.BreakIterator.DONE) {
                val pedaco = t.substring(ini, fim).trim().removeSuffix("\u200B").removeSuffix("-")
                if (pedaco.isNotEmpty()) out += pedaco
                ini = fim; fim = bi.next()
            }
            return out
        }
    }

    fun semPartirPalavra(tv: TextView, minFator: Float = 0.8f) {
        with(Estilo) {
            val base = tv.textSize
            var ajustando = false
            fun ajustar() {
                if (ajustando) return
                val w = tv.width - tv.compoundPaddingLeft - tv.compoundPaddingRight
                if (w <= 0) return
                ajustando = true
                val t = tv.text?.toString().orEmpty()
                if (t.contains('-') && !t.contains('\u200B')) tv.text = t.replace("-", "-\u200B")
                val p = android.text.TextPaint(tv.paint).apply { textSize = base }
                val maior = pedacosSemQuebra(t, tv.textLocale).maxOfOrNull { p.measureText(it + "-") } ?: 0f
                val alvo = if (maior > w) (base * w / maior).coerceAtLeast(base * minFator) else base
                if (kotlin.math.abs(tv.textSize - alvo) > 0.5f) tv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, alvo)
                ajustando = false
            }
            tv.addOnLayoutChangeListener { _, l, _, r, _, ol, _, or_, _ -> if (r - l != or_ - ol) tv.post { ajustar() } }
            tv.addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: android.text.Editable?) { if (!ajustando) tv.post { ajustar() } }
            })
        }
    }

    fun cartao(ctx: Context, icone: String, nome: CharSequence, detalhe: CharSequence? = null, alturaDp: Int = Estilo.CARTAO_ALTURA,
               aoClicar: (() -> Unit)? = null): LinearLayout {
        with(Estilo) {
            val desenho = br.paulo.tvlauncher.home.IconeCard(ctx, icone).apply { definirCor(corDoIcone(icone)) }
            val caixaV = FrameLayout(ctx).apply {
                background = caixaDoCartao(ctx)
                if (br.paulo.tvlauncher.settings.SystemLook.atual.iconeEmAzulejo) {
                    // Azulejos: o desenho escuro dentro de um quadrado cheio na cor exclusiva do ícone.
                    val azulejo = FrameLayout(ctx).apply {
                        background = fundo(ctx, br.paulo.tvlauncher.settings.IconPalette.cor(icone), 12)
                        addView(desenho, FrameLayout.LayoutParams(dp(ctx, 26), dp(ctx, 26), Gravity.CENTER))
                    }
                    addView(azulejo, FrameLayout.LayoutParams(dp(ctx, 44), dp(ctx, 44), Gravity.CENTER))
                } else addView(desenho, FrameLayout.LayoutParams(dp(ctx, 28), dp(ctx, 28), Gravity.CENTER))
            }
            val tNome = texto(ctx, Papel.CORPO, nome).apply { maxLines = 3; ellipsize = TextUtils.TruncateAt.END; setTextColor(TEXTO_2) }   // até 3 linhas (6 por fileira): "Casa e acesso remoto" não cabe em 2 (teste de telas, 27/11/2026)
            semPartirPalavra(tNome)
            val tDet = detalhe?.let { texto(ctx, Papel.LEGENDA, it).apply { maxLines = 4; ellipsize = TextUtils.TruncateAt.END; visibility = View.INVISIBLE } }
            return LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                clipChildren = false; clipToPadding = false
                isFocusable = true; isClickable = true
                contentDescription = if (detalhe != null) "$nome. $detalhe" else nome
                comoBotao(this)
                addView(caixaV, LinearLayout.LayoutParams(-1, dp(ctx, alturaDp)))
                addView(tNome, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(ctx, 10) })
                if (tDet != null) addView(tDet, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(ctx, 2) })
                if (aoClicar != null) setOnClickListener { aoClicar() }
                setOnFocusChangeListener { _, foco ->
                    focarCartao(caixaV, tNome, foco)
                    // Aconchego e Azulejos: o ícone fica sempre na cor dele (o foco é o fio ou o anel); no Vidro segue o foco.
                    val proprio = br.paulo.tvlauncher.settings.SystemLook.atual.let { it.iconeColorido || it.iconeEmAzulejo }
                    desenho.definirCor(if (foco && !proprio) corIconeNoFoco(ctx) else corDoIcone(icone))
                    tDet?.visibility = if (foco) View.VISIBLE else View.INVISIBLE
                }
            }
        }
    }

    fun focarCartao(caixaV: View, nome: TextView?, foco: Boolean) {
        with(Estilo) {
            val ctx = caixaV.context
            caixaV.background = if (foco) fundoFocado(ctx, RAIO, caixaDoCartao(ctx)) else caixaDoCartao(ctx)
            nome?.setTextColor(if (foco) TEXTO else TEXTO_2)
            caixaV.animate().scaleX(if (foco) ESCALA_CARD else 1f).scaleY(if (foco) ESCALA_CARD else 1f)
                .setDuration(FOCO_MS).setInterpolator(desacelera).start()
        }
    }

    fun corEmRepouso(tipo: String, base: Int): Int {
        with(Estilo) {
            val tema = br.paulo.tvlauncher.settings.SystemLook.atual
            return if (!altoContraste && (tema.iconeColorido || tema.iconeEmAzulejo)) br.paulo.tvlauncher.settings.IconPalette.cor(tipo) else base
        }
    }

    fun corDoIconeSolto(tipo: String): Int {
        with(Estilo) {
            val tema = br.paulo.tvlauncher.settings.SystemLook.atual
            return when {
                altoContraste -> TEXTO
                tema.iconeColorido || tema.iconeEmAzulejo -> br.paulo.tvlauncher.settings.IconPalette.cor(tipo)
                else -> TEXTO_2
            }
        }
    }

    fun azulejoDoIcone(tipo: String): Pair<Int, Int> {
        with(Estilo) {
            val tema = br.paulo.tvlauncher.settings.SystemLook.atual
            val cor = br.paulo.tvlauncher.settings.IconPalette.cor(tipo)
            return when {
                altoContraste -> ACENTO to DesignTokens.NIGHT
                tema.iconeEmAzulejo -> cor to DesignTokens.NIGHT
                tema.iconeColorido && tema.vidro -> vidroTinta(tema) to cor
                tema.iconeColorido -> (tema.caixa or (0xFF shl 24)) to cor
                else -> vidroTinta(tema) to TEXTO
            }
        }
    }

    fun corDoIcone(tipo: String): Int {
        with(Estilo) {
            val tema = br.paulo.tvlauncher.settings.SystemLook.atual
            return when {
                altoContraste -> TEXTO
                tema.iconeEmAzulejo -> DesignTokens.NIGHT
                tema.iconeColorido -> br.paulo.tvlauncher.settings.IconPalette.cor(tipo)
                else -> TEXTO_2
            }
        }
    }

    fun filaDeCartoes(ctx: Context, cartoes: List<View>, colunas: Int = cartoes.size): LinearLayout = with(Estilo) {
            LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = false; clipToPadding = false
            for (i in 0 until maxOf(colunas, cartoes.size)) {
                val v = cartoes.getOrNull(i) ?: View(ctx)
                addView(v, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i > 0) marginStart = dp(ctx, E2) })
            }
        }
    }

    fun cabecaDeFila(ctx: Context, icone: String, nome: CharSequence): LinearLayout = with(Estilo) {
            LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(br.paulo.tvlauncher.home.IconeCard(ctx, icone).apply { definirCor(TEXTO_2) },
                LinearLayout.LayoutParams(dp(ctx, 18), dp(ctx, 18)).apply { marginEnd = dp(ctx, 10) })
            addView(texto(ctx, Papel.CORPO, nome).apply { setTextColor(TEXTO_2) })
        }
    }
}
