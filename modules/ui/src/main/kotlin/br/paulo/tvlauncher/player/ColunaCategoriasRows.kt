package br.paulo.tvlauncher.player

import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.home.IconeMidia
import br.paulo.tvlauncher.player.ColunaCategorias.Companion.COR_ETIQUETA
import br.paulo.tvlauncher.player.ColunaCategorias.Linha
import br.paulo.tvlauncher.player.ColunaCategorias.Pecas
import br.paulo.tvlauncher.player.ColunaCategorias.Companion.COR_NOVOS
import br.paulo.tvlauncher.player.ColunaCategorias.Companion.corIcone
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.settings.Fontes

// As linhas da coluna de categorias: o adaptador de cada lista, a linha (ícone, selo, nome, "+12", número) e a pintura
// dela. Saíram do ColunaCategorias na fase 5 da refatoração G, sem mudar nada.

internal fun ColunaCategorias.adaptador(i: Int) = object : BaseAdapter() {
    override fun getCount() = grupos[i].size
    override fun getItem(p: Int) = grupos[i][p]
    override fun getItemId(p: Int) = p.toLong()
    override fun getView(p: Int, reuso: View?, pai: ViewGroup?): View {
        val v = reuso ?: novaLinha(if (i == 0) alturaAcao else alturaLinha)
        pintar(v, grupos[i][p])
        return v
    }
}

internal fun ColunaCategorias.novaLinha(altura: Int): View {
    val linha = LinearLayout(act).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPaddingRelative(dp(12), 0, dp(12), 0)
        layoutParams = AbsListView.LayoutParams(-1, altura)
    }
    val icone = ImageView(act)
    linha.addView(icone, LinearLayout.LayoutParams(dp((18 * escala).toInt()), dp((18 * escala).toInt())).apply { marginEnd = dp(12) })
    // Selo do serviço (listas de fora): fundo claro, letra escura, pequeno.
    val etiqueta = TextView(act).apply {
        textSize = Estilo.Leitura.DICA * escala; typeface = Fontes.nunito(700); setTextColor(Estilo.FUNDO); setPaddingRelative(dp(6), dp(1), dp(6), dp(1))
        background = GradientDrawable().apply { cornerRadius = dp(br.paulo.tvlauncher.Estilo.RAIO_PEQUENO).toFloat(); setColor(COR_ETIQUETA) }
        visibility = View.GONE
    }
    linha.addView(etiqueta, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(10) })
    // Corte no MEIO (teste 100%, 24/11/2026): "Animes/Donghuas - Dublado" e "- Legendado" viravam o mesmo
    // "Animes/Donghuas -…"; agora "Animes/Don…Dublado" e "Animes/Don…Legendado" se distinguem.
    val nome = TextView(act).apply { textSize = Estilo.Leitura.CATEGORIA * escala; typeface = fonteMedia; isSingleLine = true; ellipsize = TextUtils.TruncateAt.MIDDLE }
    linha.addView(nome, LinearLayout.LayoutParams(0, -2, 1f))
    // "+12": títulos novos desde a última visita, numa caixinha laranja (a cor de destaque; o verde-água fugia da paleta).
    val novos = TextView(act).apply {
        textSize = Estilo.Leitura.DICA; typeface = Fontes.nunito(700); setTextColor(Estilo.FUNDO); setPaddingRelative(dp(6), dp(1), dp(6), dp(1))
        background = GradientDrawable().apply { cornerRadius = dp(br.paulo.tvlauncher.Estilo.RAIO_PEQUENO).toFloat(); setColor(COR_NOVOS) }
    }
    linha.addView(novos, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(6) })
    // Folga entre o nome cortado e o número (12/11: "Reality show / Program…" encostava no 304).
    val numero = TextView(act).apply { textSize = Estilo.Leitura.CONTAGEM * escala; setTextColor(apagado); maxLines = 1 }
    linha.addView(numero, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(10) })
    linha.tag = Pecas(icone, etiqueta, nome, novos, numero)
    return linha
}

internal fun ColunaCategorias.pintar(v: View, l: Linha) {
    val p = v.tag as? Pecas ?: return
    val cor = if (l.chave == escolhida || l.destaque) ambar else papel
    p.nome.text = l.nome
    p.nome.setTextColor(cor)
    if (l.icone == null) p.icone.visibility = View.GONE else {
        p.icone.visibility = View.VISIBLE; p.icone.setImageDrawable(icone(l.icone, if (l.chave == escolhida || l.destaque) ambar else corIcone(l.icone)))
    }
    p.etiqueta.visibility = if (l.etiqueta.isEmpty()) View.GONE else View.VISIBLE
    p.etiqueta.text = l.etiqueta
    // Com etiqueta (lista do MDBList, Trakt...) o nome é uma frase: corte no FIM ("100% on Rot…"), não no meio
    // ("100%….com", teste 100% 24/11/2026). O corte no meio fica para as categorias da lista ("… - Dublado").
    p.nome.ellipsize = if (l.etiqueta.isEmpty()) TextUtils.TruncateAt.MIDDLE else TextUtils.TruncateAt.END
    p.novos.visibility = if (l.novos > 0) View.VISIBLE else View.GONE
    if (l.novos > 0) p.novos.text = act.getString(R.string.coluna_novos, milhar(l.novos))
    p.numero.text = when { l.detalhe.isNotEmpty() -> l.detalhe; l.quantos < 0 -> ""; else -> milhar(l.quantos) }
    p.numero.setTextColor(if (l.detalhe.isNotEmpty()) papel else apagado)   // contagem é valor: sem laranja
    // "Esportes, 304" para o leitor de tela e a automação (Revisão na Sala, 03/12/2026: a linha vinha sem texto). Direto
    // na linha: a ListView troca o delegate das linhas pelo dela.
    v.contentDescription = Estilo.textosAVista(v)
}

internal fun ColunaCategorias.icone(tipo: Any, cor: Int): Drawable = icones.getOrPut(tipo to cor) {
    when (tipo) {
        is IconePlayer.Tipo -> IconePlayer(tipo, cor)
        else -> IconeMidia(tipo as IconeMidia.Tipo, cor)
    }.apply { setBounds(0, 0, dp(18), dp(18)) }
}
