package br.paulo.tvlauncher.settings

import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.ConfigLauncherActivity
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.CaixaTv
import br.paulo.tvlauncher.Rtl
import br.paulo.tvlauncher.ConfigLauncherActivity.LinhaCfg
import android.text.TextUtils
import android.view.View
import android.widget.LinearLayout
import br.paulo.tvlauncher.home.WrapRow


private const val WRAP = android.view.ViewGroup.LayoutParams.WRAP_CONTENT
private const val MATCH = android.view.ViewGroup.LayoutParams.MATCH_PARENT

/** As seções das Configurações: cabeçalho, assuntos relacionados, índice e o salto para uma seção (refatoração G, 03/12/2026). Só mudou de arquivo: são extensões da ConfigLauncherActivity. */

internal fun ConfigLauncherActivity.secao(c: LinearLayout, titulo: String) {
    val v = Estilo.secao(this, titulo).apply { setPaddingRelative(dp(8), dp(Estilo.E3), 0, dp(Estilo.E1)) }
    c.addView(v)
    if (c === conteudo && indexando < 0) secoesDaAba += titulo to v   // para o índice e o "Conversa com"
}

internal fun ConfigLauncherActivity.relacionados(aba: Int, titulo: String): List<Pair<Int, String>> {
    val r = LinkedHashSet<Pair<Int, String>>()
    for (g in relacoes) {
        val l = g.map { (a, res) -> a to getString(res) }
        val k = l.indexOf(aba to titulo)
        if (k == 0) r += l.drop(1) else if (k > 0) r += l[0]
    }
    return r.toList()
}

/** No fim de cada grupo com parentes: "Conversa com" e uma pílula por grupo (com o nome da aba, se for outra). */
internal fun ConfigLauncherActivity.montarConversas(aba: Int) {
    for (n in secoesDaAba.indices.reversed()) {
        val (titulo, cabeca) = secoesDaAba[n]
        val alvos = relacionados(aba, titulo)
        if (alvos.isEmpty()) continue
        val fim = secoesDaAba.getOrNull(n + 1)?.let { conteudo.indexOfChild(it.second) } ?: conteudo.childCount
        if (conteudo.indexOfChild(cabeca) < 0 || fim < 0) continue
        val bloco = blocoDePilulas(getString(R.string.cfg_related_label), alvos.map { (a, t) ->
            (if (a == aba) t else t + " · " + abas[a].titulo) to { irParaSecao(a, t) }
        })
        conteudo.addView(bloco, fim, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(4); bottomMargin = dp(8) })
    }
}

/** Aba com 3 grupos ou mais: o índice "Nesta página" logo abaixo da explicação. OK leva ao grupo. */
internal fun ConfigLauncherActivity.montarIndice() {
    if (secoesDaAba.size < 3) return
    val bloco = blocoDePilulas(getString(R.string.cfg_index_label), secoesDaAba.map { (t, cabeca) -> t to { focarSecao(cabeca) } })
    conteudo.addView(bloco, 2, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(8) })
}

internal fun ConfigLauncherActivity.blocoDePilulas(rotulo: String, itens: List<Pair<String, () -> Unit>>): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    clipChildren = false; clipToPadding = false
    addView(Estilo.texto(context, Estilo.Papel.LEGENDA, rotulo).apply { setPaddingRelative(dp(8), 0, 0, dp(6)) })
    val linha = WrapRow(context, dp(10), dp(10)).apply { clipChildren = false; clipToPadding = false; setPaddingRelative(dp(4), 0, dp(4), 0) }
    for ((texto, ir) in itens) linha.addView(Estilo.pilula(context).apply {
        addView(Estilo.texto(context, Estilo.Papel.CORPO, texto).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        // Nome no nó da pílula, com o rótulo do bloco ("Conversa com: Confirmações, Avançado"): só com o texto no filho o
        // TalkBack não lia nada (árvore de acessibilidade da Sala, 03/12/2026). O "·" vira vírgula (não é lido solto).
        contentDescription = "$rotulo: " + texto.replace(" · ", ", ")
        setOnClickListener { ir() }
        val foco = onFocusChangeListener
        setOnFocusChangeListener { v, f -> foco?.onFocusChange(v, f); if (f) mostrarDica(noMenu = false) }
    })
    addView(linha, LinearLayout.LayoutParams(MATCH, WRAP))
}

/** Foco na primeira opção depois do cabeçalho [cabeca], rolando até o grupo aparecer inteiro no alto. */
internal fun ConfigLauncherActivity.focarSecao(cabeca: View) {
    val k = conteudo.indexOfChild(cabeca)
    if (k < 0) return
    val alvo = (k + 1 until conteudo.childCount).firstNotNullOfOrNull { primeiroFocavel(conteudo.getChildAt(it)) }
    alvo?.requestFocus()
    rolagem.post { rolagem.smoothScrollTo(0, (cabeca.top - dp(8)).coerceAtLeast(0)) }
}

/** Abre a aba [aba] (se for outra) e leva ao grupo [titulo]; sem o grupo (escondido nesta versão), fica no alto da aba. */
internal fun ConfigLauncherActivity.irParaSecao(aba: Int, titulo: String) {
    abasAbertas += aba   // levado a um grupo: mostra a aba inteira (o grupo pode estar depois do "Mais ajustes")
    if (aba != abaMontada) {
        abaAtual = aba
        // Mesmo cuidado do [irPara]: o foco sai da pílula ANTES de o conteúdo ser apagado. Sem isso o Android jogava o
        // foco no 1º item visível do menu (a 1ª aba da porta), o ouvinte dele trocava abaAtual e, 140 ms depois, a aba
        // dele abria por cima: Casa > "Painel no navegador · Acesso remoto" voltava para a Casa (caça r31, 03/12/2026).
        mostrarAbasDoUso()   // o menu já é o da porta do destino: o item [aba] fica visível e pode receber o foco
        itensMenu.getOrNull(aba)?.requestFocus()
        ui.removeCallbacks(trocarAba)
        mostrarAba(aba)
        itensMenu.forEachIndexed { j, t -> pintarItemMenu(t, foco = false, escolhido = j == abaAtual) }
    }
    conteudo.post {
        val cabeca = secoesDaAba.firstOrNull { it.first == titulo }?.second
        if (cabeca != null) focarSecao(cabeca) else primeiroFocavel(conteudo)?.requestFocus()
    }
}
