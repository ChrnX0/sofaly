package br.paulo.tvlauncher

import android.content.Context
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import br.paulo.tvlauncher.Estilo.Papel
import br.paulo.tvlauncher.home.SofalySymbol

/**
 * O diálogo único e o estado vazio do [Estilo] ([Estilo.dialogo], [Estilo.estadoVazio]), em arquivo próprio (Refatoração G,
 * fase 5, 09/12/2026: Estilo.kt tinha 1226 linhas). O corpo veio sem mudar uma letra, dentro de `with(Estilo)`, para
 * continuar enxergando as cores, letras e medidas do Estilo pelos mesmos nomes (o mesmo jeito do [StyleList]). Quem chama
 * continua chamando [Estilo.dialogo] e [Estilo.estadoVazio]: elas só repassam para cá.
 */
object StyleDialog {
    /**
     * Estado vazio ou de erro: ícone, o que aconteceu ([titulo]), o que a TV já está fazendo ou o que fazer ([texto]) e
     * até dois botões. O foco cai no primeiro botão (quem chama faz requestFocus nele se quiser). Nunca "Erro" sozinho.
     */
    fun estadoVazio(ctx: Context, icone: Drawable?, titulo: String, texto: String, vararg botoes: TextView): LinearLayout = with(Estilo) {
        LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPaddingRelative(dp(ctx, E6), dp(ctx, E6), dp(ctx, E6), dp(ctx, E6))
            // Estudo global 20/11 (ideia 6): o mascote fala nos erros e vazios. Por quê: um erro era uma frase solta no
            // canto e parecia que a TV tinha quebrado. Para quê: a pessoa vê que o Sofaly sabe o que houve e mostra a saída.
            // Como: a TV-sofá (o mesmo desenho do logo) em cima; o ícone do assunto, quando há, fica pequeno ao lado dela.
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                addView(ImageView(ctx).apply { setImageDrawable(SofalySymbol()); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO },
                    LinearLayout.LayoutParams(dp(ctx, 96), dp(ctx, 90)))
                if (icone != null) addView(ImageView(ctx).apply { setImageDrawable(icone); alpha = 0.7f },
                    LinearLayout.LayoutParams(dp(ctx, 36), dp(ctx, 36)).apply { marginStart = dp(ctx, E1) })
            // MATCH_PARENT de propósito: se esta linha tivesse largura fixa, o LinearLayout "largura do conteúdo" igualaria
            // os textos (que são MATCH_PARENT) à largura do mascote, e o título ficava cortado em 96 dp.
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(ctx, E2) })
            addView(texto(ctx, Papel.TITULO, titulo).apply { textSize = 26f; gravity = Gravity.CENTER })
            addView(texto(ctx, Papel.LEGENDA, texto).apply {
                gravity = Gravity.CENTER; maxWidth = dp(ctx, 520); textSize = Papel.CORPO.sp   // 18 sp: recado do sofá
                setLineSpacing(0f, 1.25f); setPaddingRelative(0, dp(ctx, E1 + 2), 0, dp(ctx, E3))
            // Largura do conteúdo: assim o maxWidth (linha curta, fácil de ler a 3 m) vale; em MATCH_PARENT ele é ignorado.
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            clipChildren = false; clipToPadding = false   // o botão cresce no foco: sem isso a borda de baixo saía cortada
            if (botoes.isNotEmpty()) addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                clipChildren = false; clipToPadding = false
                botoes.forEachIndexed { i, b ->
                    addView(b, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                        .apply { if (i > 0) marginStart = dp(ctx, E2) })
                }
            })
        }
    }

    /**
     * A pergunta do jeito Guiado, medida no Projectivy (Sala, 26/11/2026): uma faixa embaixo com 230 dp de altura e 20 dp
     * de margem; ícone de 72 dp, título fino e o texto à esquerda; os botões de 250 x 47 dp empilhados à direita, o
     * primeiro (o seguro) já com o foco. A tela atrás fica à vista em cima, escurecida.
     */
    private fun faixaDeBaixo(ctx: Context, sobre: String?, titulo: CharSequence, mensagem: CharSequence?, botoes: List<TextView>,
                             icone: Drawable?): FrameLayout {
        with(Estilo) {
            val cartao = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                clipChildren = false; clipToPadding = false
                minimumHeight = dp(ctx, 230)
                setPaddingRelative(dp(ctx, E3 + 8), dp(ctx, E3), dp(ctx, E3 + 8), dp(ctx, E3))
                background = fundo(ctx, CARTAO, RAIO, VIDRO_BORDA)
                if (icone != null) addView(android.widget.ImageView(ctx).apply { setImageDrawable(icone) },
                    LinearLayout.LayoutParams(dp(ctx, 72), dp(ctx, 72)).apply { marginEnd = dp(ctx, E3) })
                addView(LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    if (sobre != null) addView(texto(ctx, Papel.SECAO, sobre), LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(ctx, E1) })
                    addView(texto(ctx, Papel.TITULO, titulo).apply { textSize = 24f; typeface = fonte(300) })
                    if (!mensagem.isNullOrEmpty()) addView(texto(ctx, Papel.LEGENDA, mensagem).apply {
                        textSize = 18f; setLineSpacing(0f, 1.25f)
                    }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(ctx, E1) })
                }, LinearLayout.LayoutParams(0, -2, 1f))
                addView(LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    clipChildren = false
                    botoes.forEachIndexed { i, b ->
                        b.gravity = Gravity.CENTER; b.minHeight = dp(ctx, 47)
                        addView(b, LinearLayout.LayoutParams(dp(ctx, 250), -2).apply { if (i > 0) topMargin = dp(ctx, E1) })
                    }
                }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(ctx, E3) })
            }
            return FrameLayout(ctx).apply {
                setBackgroundColor(VEU)
                val m = dp(ctx, 20)
                addView(cartao, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { setMargins(m, m, m, m) })
            }
        }
    }

    /**
     * Diálogo único (perguntas por cima de qualquer tela: confirmar, permitir, aviso parado). Cartão opaco no padrão
     * dos painéis (raio 16, fio claro), rótulo SECAO em cima, TITULO, texto em LEGENDA e os botões em pílula
     * ([botao]) lado a lado. Devolve a tela inteira, já com o véu, para o setContentView.
     * O primeiro botão da lista é o seguro (Cancelar/Negar) e fica à esquerda; quem chama dá o foco nele.
     */
    fun dialogo(ctx: Context, sobre: String?, titulo: CharSequence, mensagem: CharSequence?, botoes: List<TextView>,
                icone: Drawable? = null, larguraDp: Int = 640, faixa: Boolean = true): FrameLayout {
        with(Estilo) {
            // Guiado (molde do Projectivy, 26/11/2026): a pergunta curta vira a faixa de baixo dele. Quem monta um cartão
            // próprio por cima (sinopse larga, QR) passa [faixa] = false ou uma largura maior e fica com o cartão do meio.
            if (faixa && larguraDp <= 640 && br.paulo.tvlauncher.home.ScreenStyle.guided(ctx)) return faixaDeBaixo(ctx, sobre, titulo, mensagem, botoes, icone)
            val cartao = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                clipChildren = false
                clipToPadding = false
                setPaddingRelative(dp(ctx, E6 - 8), dp(ctx, E3 + 8), dp(ctx, E6 - 8), dp(ctx, E3 + 8))
                background = fundo(ctx, CARTAO, RAIO, VIDRO_BORDA)
                if (icone != null) addView(android.widget.ImageView(ctx).apply { setImageDrawable(icone) },
                    LinearLayout.LayoutParams(dp(ctx, 56), dp(ctx, 56)).apply { bottomMargin = dp(ctx, E2) })
                if (sobre != null) addView(texto(ctx, Papel.SECAO, sobre).apply { gravity = Gravity.CENTER },
                    LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(ctx, E1) })
                addView(texto(ctx, Papel.TITULO, titulo).apply { textSize = 24f; gravity = Gravity.CENTER })
                if (!mensagem.isNullOrEmpty()) addView(texto(ctx, Papel.LEGENDA, mensagem).apply {
                    textSize = 18f; gravity = Gravity.CENTER; setLineSpacing(0f, 1.25f)
                }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(ctx, E2) })
                addView(LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER
                    clipChildren = false
                    botoes.forEachIndexed { i, b ->
                        addView(b, LinearLayout.LayoutParams(-2, -2).apply { if (i > 0) marginStart = dp(ctx, E2) })
                    }
                }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(ctx, E3 + 8) })
            }
            return FrameLayout(ctx).apply {
                setBackgroundColor(VEU)
                addView(cartao, FrameLayout.LayoutParams(dp(ctx, larguraDp), -2, Gravity.CENTER))
            }
        }
    }
}
