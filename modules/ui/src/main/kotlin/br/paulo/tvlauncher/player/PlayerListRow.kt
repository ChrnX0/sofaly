package br.paulo.tvlauncher.player

import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.AbsListView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.settings.Fontes

/** Vermelho da etiqueta AO VIVO: branco sobre ele passa de 4,5:1 (legível de longe). */
private const val COR_AO_VIVO = 0xFFC62828.toInt()

/** A linha de canal da coluna do meio da lista completa, saída de PlayerListaTela.kt (Refatoração G, fase 5). */

/** Peças de uma linha de canal, guardadas na tag para não procurar a cada desenho. */
internal class LinhaCanal(val numero: TextView, val logo: ImageView, val nome: TextView, val sub: TextView, val tempo: TextView, val barra: BarraTempo.Barra, val estrela: View, val vivo: View)

internal fun PlayerListaTela.novaLinhaCanal(): View {
    val linha = LinearLayout(act).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        setPaddingRelative(dp(10), dp(7), dp(12), dp(7))
        // 58 -> 70: letra maior e barra de 5 dp (13/11/2026). 24/11/2026: altura pelo conteúdo (o tempo desceu para a
        // linha da barra), nunca menos que os 70 de antes.
        layoutParams = AbsListView.LayoutParams(-1, -2)
        minimumHeight = dp((70 * escala).toInt())
    }
    val numero = TextView(act).apply { textSize = Estilo.Leitura.ITEM * escala; typeface = Fontes.nunito(600); gravity = Gravity.CENTER }
    linha.addView(numero, LinearLayout.LayoutParams(dp(50), -2))
    val logo = ImageView(act).apply {
        scaleType = ImageView.ScaleType.FIT_CENTER
        background = GradientDrawable().apply { cornerRadius = dp(br.paulo.tvlauncher.Estilo.RAIO_PEQUENO).toFloat(); setColor(Estilo.BORDA) }
        setPaddingRelative(dp(3), dp(3), dp(3), dp(3))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO   // o nome do canal já está no texto da linha
    }
    linha.addView(logo, LinearLayout.LayoutParams(dp(58), dp(40)).apply { marginEnd = dp(12) })
    val col = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
    val nome = TextView(act).apply { textSize = Estilo.Leitura.ITEM * escala; typeface = fonteMedia; setTextColor(papel); maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
    // "AO VIVO" em vermelho forte, letra branca, ao lado do nome (Esportes; acréscimo 4 do painel, 14/11/2026).
    val vivo = TextView(act).apply {
        text = act.getString(R.string.coluna_ao_vivo); textSize = Estilo.Leitura.ITEM_DETALHE; typeface = Fontes.nunito(700)
        setTextColor(0xFFFFFFFF.toInt()); setPaddingRelative(dp(8), dp(1), dp(8), dp(2)); visibility = View.GONE
        background = GradientDrawable().apply { cornerRadius = dp(br.paulo.tvlauncher.Estilo.RAIO_PEQUENO).toFloat(); setColor(COR_AO_VIVO) }
    }
    val linhaNome = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    linhaNome.addView(vivo, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) })
    linhaNome.addView(nome, LinearLayout.LayoutParams(0, -2, 1f))
    // 24/11/2026 (Sala): "falta 1 h 4 min" ao lado do programa deixava o título com 9 letras ("A Thou…"); na linha do
    // nome, cortava o canal ("Band …"). O tempo vai para a linha da barra, à direita dela: nome e programa ficam
    // com a largura toda, e o tempo fica junto do que ele mede (a barra).
    val tempo = TextView(act).apply { textSize = Estilo.Leitura.ITEM_DETALHE; setTextColor(suave); maxLines = 1 }
    val sub = TextView(act).apply { textSize = Estilo.Leitura.ITEM_DETALHE; setTextColor(suave); maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
    val linhaSub = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    linhaSub.addView(sub, LinearLayout.LayoutParams(0, -2, 1f))
    val barra = BarraTempo.Barra(act)
    col.addView(linhaNome); col.addView(linhaSub)
    val linhaBarra = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    linhaBarra.addView(barra, LinearLayout.LayoutParams(0, dp(BarraTempo.ESPESSURA_DP), 1f))
    linhaBarra.addView(tempo, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(10) })
    col.addView(linhaBarra, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) })
    linha.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
    val estrela = ImageView(act).apply { setImageDrawable(IconePlayer(IconePlayer.Tipo.ESTRELA, ambar)); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }   // "favorito" é dito pela linha (PlayerListaTela)
    linha.addView(estrela, LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginStart = dp(10) })
    linha.tag = LinhaCanal(numero, logo, nome, sub, tempo, barra, estrela, vivo)
    return linha
}
