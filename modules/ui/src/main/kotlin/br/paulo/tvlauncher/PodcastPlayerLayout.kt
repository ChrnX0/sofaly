package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import android.graphics.Canvas
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import br.paulo.tvlauncher.PodcastPlayerActivity.Acao
import br.paulo.tvlauncher.PodcastPlayerActivity.Companion.BOTAO
import br.paulo.tvlauncher.PodcastPlayerActivity.Companion.BOTAO_GRANDE
import br.paulo.tvlauncher.PodcastPlayerActivity.Companion.CAPA
import br.paulo.tvlauncher.PodcastPlayerActivity.Companion.ESPACO_BOTOES
import br.paulo.tvlauncher.PodcastPlayerActivity.Companion.FONTE_INFO
import br.paulo.tvlauncher.PodcastPlayerActivity.Companion.FONTE_PODCAST
import br.paulo.tvlauncher.PodcastPlayerActivity.Companion.FONTE_ROTULO_BOTAO
import br.paulo.tvlauncher.PodcastPlayerActivity.Companion.FONTE_TEMPO
import br.paulo.tvlauncher.PodcastPlayerActivity.Companion.FONTE_TITULO
import br.paulo.tvlauncher.PodcastPlayerActivity.Companion.MARGEM
import br.paulo.tvlauncher.PodcastPlayerActivity.Companion.TEXTO_L
import br.paulo.tvlauncher.PodcastPlayerActivity.Companion.TEXTO_X
import br.paulo.tvlauncher.PodcastPlayerActivity.Companion.TOPO
import br.paulo.tvlauncher.PodcastPlayerActivity.Companion.VEU_A
import br.paulo.tvlauncher.PodcastPlayerActivity.Companion.VEU_L
import br.paulo.tvlauncher.home.CrossMeasures
import br.paulo.tvlauncher.listen.CapaOuvir

// A montagem do player de podcast (fase 5 da refatoração G, saída de PodcastPlayerActivity.kt sem mudar
// comportamento): os véus de fundo e a árvore de Views da tela. O redesenho (atualizar) fica na tela.

/**
 * Os dois véus da tela (da esquerda para a direita e de cima para baixo) pintados uma vez numa imagem pequena e
 * esticada (30/11/2026, otimização geral). Antes eram duas Views de tela cheia com GradientDrawable: no Mali da TV
 * cada degradê de tela cheia custa ~15 ms de placa de vídeo por quadro (Fileiras, #699), e esta tela redesenha 2 a 4
 * vezes por segundo enquanto toca. Uma imagem pronta esticada é o mesmo desenho (degradês lisos) com o custo de uma.
/**
 * Os dois véus da tela (da esquerda para a direita e de cima para baixo) pintados uma vez numa imagem pequena e
 * esticada (30/11/2026, otimização geral). Antes eram duas Views de tela cheia com GradientDrawable: no Mali da TV
 * cada degradê de tela cheia custa ~15 ms de placa de vídeo por quadro (Fileiras, #699), e esta tela redesenha 2 a 4
 * vezes por segundo enquanto toca. Uma imagem pronta esticada é o mesmo desenho (degradês lisos) com o custo de uma.
 */
internal fun PodcastPlayerActivity.veusProntos(): android.graphics.drawable.Drawable {
    fun noite(a: Int) = (a shl 24) or (br.paulo.tvlauncher.DesignTokens.NIGHT and 0xFFFFFF)
    val b = br.paulo.tvlauncher.image.Images.create("PodcastPlayerActivity", VEU_L, VEU_A, android.graphics.Bitmap.Config.ARGB_8888)
    val c = Canvas(b)
    GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(noite(0x88), noite(0xCC), noite(0xE6)))
        .apply { setBounds(0, 0, VEU_L, VEU_A) }.draw(c)
    GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(noite(0), noite(0), noite(0xF0)))
        .apply { setBounds(0, 0, VEU_L, VEU_A) }.draw(c)
    return android.graphics.drawable.BitmapDrawable(resources, b).apply { isFilterBitmap = true }
}

internal fun PodcastPlayerActivity.montar(): View {
    // A raiz guarda o foco (as teclas são tratadas no dispatchKeyEvent; nenhuma view do Android anda com elas).
    val raiz = FrameLayout(this).apply {
        background = Estilo.fundoTela(this@montar); clipChildren = false
        isFocusable = true; isFocusableInTouchMode = true; descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
    }
    raizFoco = raiz
    raiz.contentDescription = getString(R.string.pod_titulo)   // até o episódio chegar (depois o desenharFoco fala o botão)
    raiz.post { raiz.requestFocus() }

    arte = ImageView(this).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP; alpha = 0f
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    raiz.addView(arte, FrameLayout.LayoutParams(-1, -1))
    // Véus: a capa desfocada dá a cor da tela, mas o texto e os botões ficam sempre legíveis.
    raiz.addView(View(this).apply { background = veusProntos() }, FrameLayout.LayoutParams(-1, -1))

    capa = CapaOuvir(this, 22f).apply { fonte(fonteForte); cobrir = true; elevation = dp(14f) }
    raiz.addView(capa, FrameLayout.LayoutParams(dpi(CAPA), dpi(CAPA)).apply { marginStart = dpi(MARGEM); topMargin = dpi(TOPO) })

    rotulo = texto(18f, Estilo.TEXTO_2, forte = true)
    podcast = texto(FONTE_PODCAST, CrossMeasures.COR_SUB, forte = true)
    titulo = texto(FONTE_TITULO, Estilo.TEXTO, forte = true, linhas = 2).apply { setLineSpacing(dp(3f), 1f) }
    info = texto(FONTE_INFO, CrossMeasures.COR_SUB)
    barra = PodcastTimeBar(this)
    passou = texto(FONTE_TEMPO, Estilo.TEXTO)
    termina = texto(FONTE_TEMPO, CrossMeasures.COR_SUB).apply { gravity = Gravity.CENTER_HORIZONTAL }
    falta = texto(FONTE_TEMPO, Estilo.TEXTO).apply { gravity = Gravity.END }
    val tempos = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        addView(passou, LinearLayout.LayoutParams(0, -2, 1f))
        addView(termina, LinearLayout.LayoutParams(0, -2, 2f))
        addView(falta, LinearLayout.LayoutParams(0, -2, 1f))
    }
    botoes = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; clipChildren = false; clipToPadding = false }
    for (a in Acao.entries) {
        val v = PodcastButton(this, if (a == Acao.ALTERNAR) BOTAO_GRANDE else BOTAO, a == Acao.ALTERNAR)
        vistas[a] = v
        botoes.addView(v, LinearLayout.LayoutParams(dpi(v.lado), dpi(v.lado)).apply { if (a != Acao.VOLTAR) marginStart = dpi(ESPACO_BOTOES) })
    }
    rotuloBotao = texto(FONTE_ROTULO_BOTAO, Estilo.TEXTO, forte = true)

    val coluna = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false
        addView(rotulo, LinearLayout.LayoutParams(-1, -2))
        addView(podcast, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dpi(12) })
        addView(titulo, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dpi(8) })
        addView(info, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dpi(8) })
        addView(barra, LinearLayout.LayoutParams(-1, dpi(26)).apply { topMargin = dpi(20) })
        addView(tempos, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dpi(4) })
        addView(botoes, LinearLayout.LayoutParams(-2, dpi(BOTAO_GRANDE + 8)).apply { topMargin = dpi(16) })
        addView(rotuloBotao, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dpi(8) })
    }
    raiz.addView(coluna, FrameLayout.LayoutParams(dpi(TEXTO_L), -2).apply { marginStart = dpi(TEXTO_X); topMargin = dpi(TOPO) })

    // Pé: "▼ A seguir: <próximo>" enquanto a fila está fechada.
    dica = texto(FONTE_INFO, CrossMeasures.COR_SUB)
    raiz.addView(dica, FrameLayout.LayoutParams(dpi(960 - 2 * MARGEM), -2, Gravity.BOTTOM or Gravity.START).apply { marginStart = dpi(MARGEM); bottomMargin = dpi(28) })

    // A fila "A seguir": sobe do pé com ▼.
    fila = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; clipChildren = false; clipToPadding = false }
    painel = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false
        setPaddingRelative(dpi(MARGEM), dpi(14), dpi(MARGEM), dpi(22))
        background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xE6121212.toInt(), 0xFA121212.toInt()))
        addView(texto(18f, Estilo.TEXTO_2).apply { text = getString(R.string.pl_a_seguir) },
            LinearLayout.LayoutParams(-1, -2))
        addView(fila, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dpi(10) })
        visibility = View.INVISIBLE
    }
    raiz.addView(painel, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
    return raiz
}
