package br.paulo.tvlauncher.player

import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.resources.R
import java.util.Date

/** A ficha do canal em foco, à direita da lista completa, saída de PlayerListaTela.kt (Refatoração G, fase 5). */

internal fun PlayerListaTela.montarDetalhe(): View {
    val col = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        background = GradientDrawable().apply { cornerRadius = dp(br.paulo.tvlauncher.Estilo.RAIO).toFloat(); setColor(Estilo.alfa(Estilo.FUNDO, 0xCC)) }
        setPaddingRelative(dp(18), dp(18), dp(18), dp(16))
    }
    detLogo = ImageView(act).apply { scaleType = ImageView.ScaleType.FIT_START }
    col.addView(detLogo, LinearLayout.LayoutParams(dp(120), dp(64)))
    detCanal = TextView(act).apply { textSize = Estilo.Leitura.AVISO; setTextColor(suave); maxLines = 2; ellipsize = TextUtils.TruncateAt.END }
    col.addView(detCanal, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
    detTitulo = TextView(act).apply { textSize = Estilo.Leitura.PROGRAMA; typeface = fonteMedia; setTextColor(papel); maxLines = 3; ellipsize = TextUtils.TruncateAt.END }
    col.addView(detTitulo, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
    detHorario = TextView(act).apply { textSize = Estilo.Leitura.ITEM_DETALHE; setTextColor(suave) }
    col.addView(detHorario, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
    detBarra = BarraTempo.Barra(act)
    col.addView(detBarra, LinearLayout.LayoutParams(-1, dp(BarraTempo.ESPESSURA_DP)).apply { topMargin = dp(8) })
    detDescricao = TextView(act).apply { textSize = Estilo.Leitura.ITEM_DETALHE; setTextColor(suave); maxLines = 5; ellipsize = TextUtils.TruncateAt.END; setLineSpacing(0f, 1.15f) }
    col.addView(detDescricao, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
    // 24/11/2026 (Paulo viu na Sala): o "DEPOIS" saía cortado ao meio. RodapeFicha mostra só o que cabe inteiro.
    // Paulo, 26/11/2026: sem dica de teclas na ficha do canal (as teclas ficam em Configurações > Ajuda)
    detSeguir = RodapeFicha(act)
    col.addView(detSeguir, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(12) })
    return col
}

internal fun PlayerListaTela.mostrarDetalhe(c: Canal?) {
    detSeguir.trocarTopo(emptyList())
    if (c == null) {
        detLogo.setImageDrawable(null); detCanal.text = ""; detHorario.text = ""; detDescricao.text = ""
        detBarra.visibility = View.INVISIBLE
        detTitulo.text = act.getString(if (chave == PlayerLista.FAVORITOS) R.string.player_sem_favoritos else R.string.player_categoria_vazia)
        return
    }
    PlayerLogos.carregar(act, c.logo, detLogo)
    detCanal.text = listOf(c.numero.toString(), c.nome, PlayerLista.nomeExibido(c.grupo)).filter { it.isNotEmpty() }.joinToString("  ·  ")
    val agora = System.currentTimeMillis()
    val prox = c.guiaId.takeIf { it.isNotEmpty() }?.let { guia.proximos(it, agora, 4) }.orEmpty()
    val atual = prox.firstOrNull()?.takeIf { agora >= it.inicio }
    if (atual == null) {
        detTitulo.text = c.nome
        detHorario.text = when {
            prox.isNotEmpty() -> ""
            baixandoGuia && c.guiaId.isNotEmpty() -> act.getString(R.string.player_guia_carregando)
            else -> act.getString(R.string.player_sem_guia)
        }
        detBarra.visibility = View.INVISIBLE
        detDescricao.text = ""
    } else {
        detTitulo.text = atual.titulo
        // Arredonda para cima, como a linha do canal (BarraTempo.duracao): antes o detalhe dizia "faltam 8 min" ao lado
        // de "faltam 9 min" na lista (Sala, 16/11/2026). A unidade fica na frase traduzida.
        // 18/11/2026: o tempo no formato único do app (BarraTempo.duracao): "64 min" ao lado de "1 h 04" confundia.
        detHorario.text = hora.format(Date(atual.inicio)) + " – " + hora.format(Date(atual.fim)) + " · " +
            // 24/11/2026 (teste 100%): "falta 1 h 37 min" como a lista ao lado (era "faltam" sempre), inteiro numa linha.
            BarraTempo.faltam(act, BarraTempo.duracao(atual.fim - agora)).replace(' ', '\u00A0') +
            (atual.categoria.takeIf { it.isNotEmpty() }?.let { "\u00A0· $it" } ?: "")
        detBarra.visibility = View.VISIBLE
        detBarra.fracao = guia.progresso(atual, agora)
        detDescricao.text = atual.descricao
    }
    val depois = prox.filter { it !== atual }.take(3)
    // Pente fino 19/11/2026 (Sala): sinopse de 5 linhas + a dica comiam o espaço e o "DEPOIS" ficava sem nenhum
    // programa embaixo. Com programas a seguir, a sinopse cede: 3 linhas.
    // Teste 100% (Sala, 23/11/2026): com horário em 2 linhas e a dica em 4, 3 linhas de sinopse ainda deixavam o "DEPOIS"
    // só com meia linha cortada. Com programas a seguir, a sinopse fica em 2.
    detDescricao.maxLines = if (depois.isNotEmpty()) 2 else 5
    if (depois.isNotEmpty()) {
        // Sem o recuo de 10 dp do rótulo das colunas: aqui ele alinha com a sinopse e o título (antes ficava 10 dp para dentro).
        detSeguir.trocarTopo(listOf<View>(rotulo().apply { text = act.getString(R.string.player_depois); setPaddingRelative(0, dp(4), 0, dp(8)) }) +
        depois.map { p ->
            TextView(act).apply {
                text = "${hora.format(Date(p.inicio))}   ${p.titulo}"; textSize = Estilo.Leitura.ITEM_DETALHE; setTextColor(papel)
                // 24/11/2026: título longo ("Vale a Pena Ver de Novo - A Dona do Pedaço") desce para a 2ª linha em vez
                // de virar "…"; o pé da ficha só mostra a linha se ela couber inteira.
                maxLines = 2; ellipsize = TextUtils.TruncateAt.END; setPaddingRelative(0, dp(3), 0, dp(3))
            }
        })
    }
}
