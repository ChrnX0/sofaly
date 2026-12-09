package br.paulo.tvlauncher.privilege

import android.app.Activity
import android.content.pm.ApplicationInfo
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.view.Gravity
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import br.paulo.tvlauncher.image.Images
import br.paulo.tvlauncher.settings.Fontes
import br.paulo.tvlauncher.settings.Tema
import br.paulo.tvlauncher.Estilo

/**
 * O cartão do pedido de um app para usar o que o launcher empresta (shell: PedidoShizukuActivity; Device Owner:
 * PedidoDhizukuActivity). Enxugamento da G (01/12/2026): as duas telas montavam o mesmo cartão em cópias.
 * Ícone e nome do app, o texto e os botões; o 1º botão é o Negar e começa com o foco (o padrão é o seguro).
 * [largura], [folgaBotao] (lados do botão) e [entreBotoes] em dp, as medidas de cada tela.
 */
object LendRequestCard {
    fun mostrar(a: Activity, ai: ApplicationInfo, titulo: String, texto: String, botoes: List<Pair<String, () -> Unit>>,
                largura: Int, folgaBotao: Int, entreBotoes: Int) {
        fun dp(v: Int) = Estilo.dp(a, v)
        val tema = Tema.atual(a)
        fun botao(rotulo: String, aoClicar: () -> Unit) = TextView(a).apply {
            text = rotulo
            setTextColor(Color.WHITE)
            textSize = 20f
            typeface = Fontes.uiMedia(a, tema)
            gravity = Gravity.CENTER
            setPaddingRelative(dp(folgaBotao), dp(14), dp(folgaBotao), dp(14))
            isFocusable = true
            background = StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_focused),
                    GradientDrawable().apply { cornerRadius = dp(28).toFloat(); setColor(0x55FFFFFF) })
                addState(intArrayOf(), GradientDrawable().apply { cornerRadius = dp(28).toFloat(); setColor(0x1AFFFFFF) })
            }
            setOnClickListener { aoClicar() }
            Estilo.comoBotao(this)
        }
        val vistos = botoes.map { (rotulo, acao) -> botao(rotulo, acao) }
        val painel = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPaddingRelative(dp(32), dp(28), dp(32), dp(24))
            background = GradientDrawable().apply { cornerRadius = dp(Estilo.RAIO).toFloat(); setColor(0xF01E1E1E.toInt()) }
            addView(ImageView(a).apply { setImageDrawable(Images.systemIcon("privilege/LendRequestCard", a.packageManager, ai)) },
                LinearLayout.LayoutParams(dp(64), dp(64)).apply { bottomMargin = dp(14) })
            addView(TextView(a).apply {
                text = titulo
                setTextColor(Color.WHITE); textSize = 24f; gravity = Gravity.CENTER
                typeface = Fontes.uiMedia(a, tema)
            })
            addView(TextView(a).apply {
                text = texto
                setTextColor(0xCCFFFFFF.toInt()); textSize = 18f; gravity = Gravity.CENTER
                typeface = Fontes.ui(a, tema)
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(10); bottomMargin = dp(22)
            })
            addView(LinearLayout(a).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                vistos.forEachIndexed { i, b ->
                    addView(b, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                        .apply { if (i < vistos.lastIndex) marginEnd = dp(entreBotoes) })
                }
            })
        }
        a.setContentView(LinearLayout(a).apply {
            gravity = Gravity.CENTER
            setBackgroundColor(0xCC000000.toInt())
            addView(painel, LinearLayout.LayoutParams(dp(largura), ViewGroup.LayoutParams.WRAP_CONTENT))
        })
        vistos.first().requestFocus()
    }
}
