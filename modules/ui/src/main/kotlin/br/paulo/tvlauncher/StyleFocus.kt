package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import android.content.Context
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import br.paulo.tvlauncher.Estilo.Papel

/**
 * O FOCO do [Estilo]: o fundo do item focado em cada jeito (Quadro, Véu, Fio, Anel), o foco de cartão e de linha, em arquivo próprio (Refatoração G, 10/12/2026: Estilo.kt tinha 1131 linhas,
 * dividido por assunto). O corpo veio sem mudar uma letra, dentro de `with(Estilo)`, para continuar enxergando as cores,
 * letras e medidas do Estilo pelos mesmos nomes (o mesmo jeito do [StyleList] e do [StyleDialog]). Quem chama continua
 * chamando `Estilo.<função>`: no Estilo cada uma só repassa para cá, com os mesmos padrões.
 */
object StyleFocus {
    fun traco(ctx: Context, cor: Int = Estilo.ACENTO): Drawable = with(Estilo) {
            Traco(dp(ctx, 4).toFloat(), dp(ctx, 6).toFloat(), dp(ctx, 10).toFloat(), dp(ctx, 14).toFloat(), cor)
    }

    fun fioBaixo(ctx: Context): Drawable = with(Estilo) {
            FioBaixo(dp(ctx, 1).toFloat(), dp(ctx, E2).toFloat())
    }

    fun fundoFocado(ctx: Context, raioDp: Int, base: Drawable? = null): Drawable = with(Estilo) {
            when (focoAtual(ctx)) {
            br.paulo.tvlauncher.settings.FocusStyle.BOX -> fundo(ctx, FOCO, raioDp)
            br.paulo.tvlauncher.settings.FocusStyle.VEIL -> fundo(ctx, VEU_TINTA, raioDp, VEU_BORDA, VEU_BORDA_DP)
            br.paulo.tvlauncher.settings.FocusStyle.LINE ->
                if (base == null) traco(ctx) else android.graphics.drawable.LayerDrawable(arrayOf(base, traco(ctx)))
            // Anel laranja de 3 dp, como o da barra da HOME, sobre um véu laranja bem leve (o texto continua claro).
            // Padrão do protótipo aprovado (Paulo, 26/11/2026): vidro claro com o anel laranja FINO; o véu laranja virava marrom.
            // Padrão das Fileiras (prévia aprovada 26/11/2026): caixa mais clara com borda creme de 3 dp; o ícone fica laranja
            // ([corIconeNoFoco]). Era vidro claro com anel laranja fino.
            br.paulo.tvlauncher.settings.FocusStyle.RING -> fundo(ctx, FOCO_CARTAO, raioDp, TEXTO, ANEL_DP)
        }
    }

    fun focoCard(v: View) {
        with(Estilo) {
            val ctx = v.context
            v.setOnFocusChangeListener { view, foco ->
                val jeito = focoAtual(ctx)
                view.foreground = if (!foco) null else when (jeito) {
                    br.paulo.tvlauncher.settings.FocusStyle.BOX -> fundo(ctx, 0, RAIO + 3, FOCO, 3)
                    // Cartão com o vidro fosco: só o fio creme por cima (o vidro claro sobre o cartão deixava o laranja do
                    // texto com 3,8:1, Placar, 01/12/2026); o cartão cresce como nos outros jeitos.
                    br.paulo.tvlauncher.settings.FocusStyle.VEIL -> fundo(ctx, 0, RAIO + 1, VEU_BORDA, VEU_BORDA_DP)
                    br.paulo.tvlauncher.settings.FocusStyle.LINE -> traco(ctx)
                    br.paulo.tvlauncher.settings.FocusStyle.RING -> fundo(ctx, 0, RAIO + ANEL_DP, TEXTO, ANEL_DP)
                }
                view.animate().scaleX(if (foco) ESCALA_CARD else 1f).scaleY(if (foco) ESCALA_CARD else 1f)
                    .translationZ(if (foco && jeito == br.paulo.tvlauncher.settings.FocusStyle.BOX) dp(ctx, 8).toFloat() else 0f)
                    .setDuration(FOCO_MS).setInterpolator(desacelera).start()
            }
        }
    }

    fun focoLinha(v: View, vararg textos: Pair<TextView, Papel>) {
        with(Estilo) {
            val ctx = v.context
            // 26/11/2026 (Paulo): cada opção é uma caixa cheia, como no painel web (era só um fio embaixo, régua de 22/11).
            val normal = caixa(ctx)
            v.background = normal
            v.setOnFocusChangeListener { view, foco ->
                view.background = if (foco) fundoFocado(ctx, RAIO, normal) else normal
                for ((t, papel) in textos) {
                    if (!foco) t.setTextColor(t.getTag(R.id.estilo_cor_normal) as? Int ?: papel.cor)
                    pintarFocado(t, foco, when {
                        papel == Papel.LEGENDA || papel == Papel.SECAO -> TEXTO_NO_FOCO_2
                        t.getTag(R.id.estilo_cor_normal) == ACENTO -> ACENTO_NO_FOCO
                        else -> TEXTO_NO_FOCO
                    })
                    // Legenda e explicação continuam um tom abaixo do título no Fio e no Véu (só o título acende).
                    if (foco && !focoEscurece(ctx) && (papel == Papel.LEGENDA || papel == Papel.SECAO)) t.setTextColor(TEXTO_2)
                }
                view.animate().scaleX(if (foco) ESCALA_LINHA else 1f).scaleY(if (foco) ESCALA_LINHA else 1f)
                    .setDuration(FOCO_MS).setInterpolator(desacelera).start()
            }
        }
    }

    fun focarLinha(v: View, foco: Boolean) {
        with(Estilo) {
            v.background = superficie(v.context, foco)
            val cor = if (focoEscurece(v.context)) TEXTO_NO_FOCO else TEXTO
            if (v is ViewGroup) tingir(v, if (foco) cor else null, if (foco) corIconeNoFoco(v.context) else null)
            else if (v is TextView) {
                if (v.getTag(R.id.estilo_cor_normal) == null) v.setTag(R.id.estilo_cor_normal, v.currentTextColor)
                v.setTextColor(if (foco) cor else v.getTag(R.id.estilo_cor_normal) as Int)
            }
        }
    }

    fun tingirNoFoco(v: View, foco: Boolean) {
        with(Estilo) {
            val escurece = foco && focoEscurece(v.context)
            if (v is ViewGroup) {
                // Só devolve as cores de quem foi tingido (marca no próprio contêiner): nos outros focos nada é tocado.
                if (escurece) { v.setTag(R.id.tingido_no_foco, true); tingir(v, TEXTO_NO_FOCO, corIconeNoFoco(v.context)) }
                else if (v.getTag(R.id.tingido_no_foco) == true) { v.setTag(R.id.tingido_no_foco, null); tingir(v, null) }
            } else if (v is TextView) {
                if (escurece) { if (v.getTag(R.id.estilo_cor_normal) == null) v.setTag(R.id.estilo_cor_normal, v.currentTextColor); v.setTextColor(TEXTO_NO_FOCO) }
                else (v.getTag(R.id.estilo_cor_normal) as? Int)?.let { v.setTextColor(it); v.setTag(R.id.estilo_cor_normal, null) }
            }
        }
    }

    private class Traco(val larg: Float, val margem: Float, val minA: Float, val maxA: Float, cor: Int) : Drawable() {
        private val tinta = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = cor }
        private val r = android.graphics.RectF()
        override fun draw(c: android.graphics.Canvas) {
            val b = bounds
            val a = (b.height() * 0.3f).coerceIn(minA, maxA)
            val x = b.left + margem
            r.set(x, b.exactCenterY() - a / 2f, x + larg, b.exactCenterY() + a / 2f)
            c.drawRoundRect(r, larg / 2f, larg / 2f, tinta)
        }
        override fun setAlpha(alpha: Int) { tinta.alpha = alpha }
        override fun setColorFilter(cf: android.graphics.ColorFilter?) {}
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
    }

    private class FioBaixo(val esp: Float, val recuo: Float) : Drawable() {
        private val tinta = android.graphics.Paint().apply { color = Estilo.FIO }
        override fun draw(c: android.graphics.Canvas) {
            val b = bounds
            c.drawRect(b.left + recuo, b.bottom - esp, b.right - recuo, b.bottom.toFloat(), tinta)
        }
        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(cf: android.graphics.ColorFilter?) {}
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
    }
}
