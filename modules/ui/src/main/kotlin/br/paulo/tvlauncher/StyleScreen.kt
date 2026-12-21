package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import android.content.Context
import android.graphics.drawable.Drawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import br.paulo.tvlauncher.Estilo.Papel
import br.paulo.tvlauncher.home.FundoEscuroPronto
import br.paulo.tvlauncher.home.World

/**
 * As peças de TELA do [Estilo]: título, fundo, molde de lista, linha de texto, barra de dicas e a informação do item em foco, em arquivo próprio (Refatoração G, 10/12/2026: Estilo.kt tinha 1131 linhas,
 * dividido por assunto). O corpo veio sem mudar uma letra, dentro de `with(Estilo)`, para continuar enxergando as cores,
 * letras e medidas do Estilo pelos mesmos nomes (o mesmo jeito do [StyleList] e do [StyleDialog]). Quem chama continua
 * chamando `Estilo.<função>`: no Estilo cada uma só repassa para cá, com os mesmos padrões.
 */
object StyleScreen {
    fun barraDicas(ctx: Context, vararg dicas: Pair<String, String>): ViewGroup = with(Estilo) {
            LinhaQuebravel(ctx, dp(ctx, 20), dp(ctx, 8)).apply {
            // Estudo global 20/11 (ideia 5): a barra de dicas ocupava a tela para sempre (Paulo já tinha tirado a de Filmes).
            // Por quê: depois de aprender as teclas, a dica é só ruído. Para quê: a tela fica com o que importa. Como: cada
            // tela mostra as dicas nas 3 primeiras aberturas e depois some (a ajuda continua em Configurações > Ajuda).
            // Paulo, 26/11/2026 (protótipo aprovado): "não precisa disso". A linha de teclas não aparece em tela nenhuma; as
            // teclas continuam em Configurações > Ajuda. A peça fica para não mexer nos chamadores.
            visibility = View.GONE
            for ((tecla, acao) in dicas) addView(LinearLayout(ctx).apply {
                // tecla + ação juntas: numa linha que não cabe, a dupla quebra inteira (nunca a tecla de um lado e a ação do outro)
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(TextView(ctx).apply {
                    // Régua 22/11/2026: a tecla sem moldura e sem negrito; só um tom acima da ação.
                    text = tecla; setTextSize(TypedValue.COMPLEX_UNIT_SP, LISTA_FONTE_DICA); typeface = fonte(400); setTextColor(TEXTO_2)
                    includeFontPadding = false
                })
                addView(TextView(ctx).apply {
                    text = acao; setTextSize(TypedValue.COMPLEX_UNIT_SP, LISTA_FONTE_DICA); typeface = fonte(400); setTextColor(TEXTO_3)
                    includeFontPadding = false; setShadowLayer(dp(ctx, 6).toFloat(), 0f, 0f, 0x99000000.toInt())
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(ctx, 8) })
            }, ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
    }

    fun tituloTela(ctx: Context, titulo: String): TextView = with(Estilo) {
            texto(ctx, Papel.TITULO, titulo).apply {
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            tag = TAG_TITULO
            // Título sempre à esquerda, como no inglês: em árabe o texto se alinharia à direita e ficaria por baixo do
            // relógio do canto (o app não espelha o layout; o manifest não declara supportsRtl, e por isso o Android ignora
            // textAlignment: só a gravidade ABSOLUTA, LEFT em vez de START, segura o alinhamento).
            gravity = (gravity and android.view.Gravity.VERTICAL_GRAVITY_MASK) or android.view.Gravity.START
            br.paulo.tvlauncher.home.WorldMark.marcar(ctx, this)   // azulejo + traço na cor do mundo (telas de Assistir/Ouvir/Jogar)
        }
    }

    fun fundoTela(ctx: Context): Drawable = with(Estilo) {
            // Alto contraste (crítica de design 19/11/2026): fundo chapado preto, sem brilho nem degradê atrás do texto.
            // Com a barra única, a foto da barra borrada (GlassBackground, coerência das telas 24/11/2026); senão o grafite.
            // Desde 26/11/2026 (Paulo: "a arte com véu escuro era para ser adotada em tudo"): a foto do fundo da HOME, nítida,
            // sob um véu que escurece até o Noite embaixo, em toda tela e em qualquer HOME. O Vidro (foto borrada) segue para
            // quem o escolheu no Jeito das telas; sem foto (fundo "do tema"), o grafite.
            if (altoContraste) android.graphics.drawable.ColorDrawable(0xFF000000.toInt())
            else (if (br.paulo.tvlauncher.home.ScreenStyle.of(ctx) == br.paulo.tvlauncher.home.ScreenStyle.GLASS) br.paulo.tvlauncher.home.GlassBackground.of(ctx) else null)
                ?: br.paulo.tvlauncher.home.GlassBackground.veiled(ctx) ?: FundoGrafite(World.of(ctx))
    }

    fun fundoEntrada(ctx: Context): Drawable = with(Estilo) {
            (if (br.paulo.tvlauncher.home.ScreenStyle.barra(ctx)) br.paulo.tvlauncher.home.GlassBackground.strip(ctx) else null) ?: fundoTela(ctx)
    }

    fun tirarCorDaJanelaSeCoberta(a: android.app.Activity) {
        with(Estilo) {
            val conteudo = a.findViewById<android.view.ViewGroup>(android.R.id.content) ?: return
            val raiz = conteudo.getChildAt(0) ?: return
            val lp = raiz.layoutParams ?: return
            if ((raiz.background !is FundoGrafite && raiz.background !is br.paulo.tvlauncher.home.GlassDrawable) || lp.width != android.view.ViewGroup.LayoutParams.MATCH_PARENT ||
                lp.height != android.view.ViewGroup.LayoutParams.MATCH_PARENT) return
            a.window.setBackgroundDrawable(null)
        }
    }

    fun telaLista(ctx: Context, titulo: String, subtitulo: String? = null, dicas: Boolean = true): Pair<View, LinearLayout> {
        with(Estilo) {
            // Título e subtítulo fixos; só as linhas rolam (12/11/2026, moldura da HOME): rolando tudo, as linhas passavam por
            // baixo da hora da moldura (Moldura.kt), que fica parada no alto à direita.
            val raiz = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                background = fundoTela(ctx)
                // clipChildren = true: as linhas roladas ficam dentro da rolagem e não passam por cima do título (15/11/2026).
                clipChildren = true; clipToPadding = false
                setPaddingRelative(dp(ctx, MARGEM_LATERAL), dp(ctx, MARGEM_VERTICAL + 9), dp(ctx, MARGEM_LATERAL), 0)
                addView(tituloTela(ctx, titulo))
                if (subtitulo != null) addView(texto(ctx, Papel.LEGENDA, subtitulo), LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(ctx, 4) })
            }
            val coluna = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                clipChildren = false; clipToPadding = false
                // Folga de cima (E2) dentro da rolagem: a linha focada cresce 2% e não pode ser cortada pela borda dela.
                setPaddingRelative(0, dp(ctx, E2), 0, dp(ctx, MARGEM_VERTICAL + 16))
            }
            raiz.addView(android.widget.ScrollView(ctx).apply {
                isVerticalScrollBarEnabled = false; clipChildren = false; clipToPadding = false; isFillViewport = true
                // Sem foco próprio: o foco vai direto na 1ª linha (no teste de telas ele parava na rolagem e nada aparecia focado).
                isFocusable = false
                // Esmaecer nas pontas (crítica de design 19/11/2026): quando há mais linhas acima/abaixo, a borda some em
                // degradê em vez de cortar a linha seca; o Android só desenha o degradê do lado que ainda tem o que rolar.
                isVerticalFadingEdgeEnabled = true; setFadingEdgeLength(dp(ctx, 48))
                // Folga E2 dos lados (padding aqui, margem negativa abaixo): as linhas ficam no mesmo lugar, e a focada,
                // 2% maior, ainda cabe no recorte da raiz.
                setPaddingRelative(dp(ctx, E2), 0, dp(ctx, E2), 0)
                addView(coluna)
            }, LinearLayout.LayoutParams(-1, 0, 1f).apply { marginStart = -dp(ctx, E2); marginEnd = -dp(ctx, E2) })
            // Regra das telas (23/11/2026): toda lista termina com a mesma barra de dicas do controle, parada embaixo.
            // Quem tem teclas próprias (teclado, teste de teclas, a home simples) passa dicas = false e põe a sua.
            if (dicas) raiz.addView(barraDicas(ctx, "▲▼" to ctx.getString(R.string.cl_dica_escolher),
                "OK" to ctx.getString(R.string.cl_dica_mudar), ctx.getString(R.string.cl_tecla_voltar) to ctx.getString(R.string.cl_dica_sair)),
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(ctx, E1); bottomMargin = dp(ctx, MARGEM_VERTICAL) })
            return raiz to coluna
        }
    }

    fun telaBase(ctx: Context): FrameLayout = with(Estilo) {
            FrameLayout(ctx).apply {
            background = fundoTela(ctx)
            setPaddingRelative(dp(ctx, MARGEM_LATERAL), dp(ctx, MARGEM_VERTICAL), dp(ctx, MARGEM_LATERAL), dp(ctx, MARGEM_VERTICAL))
        }
    }

    fun linhaTexto(ctx: Context, conteudo: CharSequence = ""): TextView = with(Estilo) {
            texto(ctx, Papel.CORPO, conteudo).apply {
            isFocusable = true; isClickable = true
            comoBotao(this)
            setPaddingRelative(dp(ctx, 20), dp(ctx, 14), dp(ctx, 20), dp(ctx, 14))
            // Régua 22/11/2026, como a linha das Configurações: sem caixa, um fio embaixo; o foco segue Ajuste fino > Foco
            // (teste 100%, 23/11/2026: Extras e as telas desta linha ainda tinham a caixa antiga).
            background = caixa(ctx)
            setOnFocusChangeListener { v, foco ->
                focarLinha(v, foco)
                v.background = if (foco) fundoFocado(v.context, RAIO, caixa(v.context)) else caixa(v.context)
                v.animate().scaleX(if (foco) ESCALA_LINHA else 1f).scaleY(if (foco) ESCALA_LINHA else 1f).setDuration(FOCO_MS).start()
            }
        }
    }

    fun infoFoco(nome: String, nota: Float?, resto: List<String>): CharSequence {
        with(Estilo) {
            val sb = android.text.SpannableStringBuilder(nome)
            sb.setSpan(android.text.style.AbsoluteSizeSpan(24, true), 0, sb.length, 0)
            sb.setSpan(android.text.style.ForegroundColorSpan(TEXTO), 0, sb.length, 0)
            sb.setSpan(android.text.style.TypefaceSpan(fonte(600)), 0, sb.length, 0)
            val ini = sb.length
            sb.append("   ")
            if (nota != null && nota > 0f) {
                val i = sb.length
                sb.append("★ " + String.format(java.util.Locale.getDefault(), "%.1f", nota))
                sb.setSpan(android.text.style.ForegroundColorSpan(ATENCAO), i, sb.length, 0)
                if (resto.isNotEmpty()) sb.append("  ·  ")
            }
            sb.append(resto.joinToString("  ·  "))
            sb.setSpan(android.text.style.AbsoluteSizeSpan(14, true), ini, sb.length, 0)
            return sb
        }
    }

    private class FundoGrafite(private val mundo: World) : Drawable() {
        override fun draw(c: android.graphics.Canvas) {
            c.save(); c.translate(bounds.left.toFloat(), bounds.top.toFloat())
            FundoEscuroPronto.desenhar(c, bounds.width().toFloat(), bounds.height().toFloat(), mundo)   // uma imagem pronta (Fundos.kt)
            c.restore()
        }
        override fun setAlpha(alpha: Int) {}   // opaco sempre (ninguém usa alfa neste fundo)
        override fun setColorFilter(cf: android.graphics.ColorFilter?) {}
        @Deprecated("Deprecated in Java") override fun getOpacity() = android.graphics.PixelFormat.OPAQUE
    }
}
