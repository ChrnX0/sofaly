package br.paulo.tvlauncher.settings

import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.ConfigLauncherActivity
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.CaixaTv
import br.paulo.tvlauncher.Rtl
import br.paulo.tvlauncher.LinhaCfg
import android.content.Context
import android.text.TextUtils
import android.view.View
import android.widget.LinearLayout
import br.paulo.tvlauncher.home.WrapRow


private const val WRAP = android.view.ViewGroup.LayoutParams.WRAP_CONTENT
private const val MATCH = android.view.ViewGroup.LayoutParams.MATCH_PARENT

/** As seções das Configurações: cabeçalho, assuntos relacionados, índice e o salto para uma seção (refatoração G, 03/12/2026). Só mudou de arquivo: são extensões da ConfigLauncherActivity. */

internal fun ConfigLauncherActivity.secao(c: LinearLayout, titulo: String) {
    val v = Estilo.secao(this, titulo).apply { setPaddingRelative(dp(8), dp(Estilo.E3), 0, dp(Estilo.E1)); tag = "secao" }
    c.addView(v)
    if (indexando >= 0) return
    val m = montagem
    if (m != null && c === m.coluna) m.secoes += titulo to v   // grupo sendo montado fora da tela
    else if (c === conteudo) secoesDaAba += titulo to v        // para o índice e o "Conversa com"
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
            (if (a == aba) listOf(t) else listOf(t, abas[a].titulo)) to { irParaSecao(a, t) }
        })
        conteudo.addView(bloco, fim, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(4); bottomMargin = dp(8) })
    }
}

/** Aba com 3 grupos ou mais: o índice "Nesta página" logo abaixo da explicação. OK leva ao grupo. */
internal fun ConfigLauncherActivity.montarIndice() {
    if (secoesDaAba.size < 3) return
    val bloco = blocoDePilulas(getString(R.string.cfg_index_label), secoesDaAba.map { (t, cabeca) -> listOf(t) to { focarSecao(cabeca) } })
    conteudo.addView(bloco, 2, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(8) })
}

/**
 * O nome que o nó de uma pílula de [blocoDePilulas] leva: o rótulo do bloco e as partes da pílula ("Conversa com:
 * Confirmações, Avançado"). O "rótulo: valor" vem do recurso de cada língua (francês "Fonctionne avec : …", japonês e
 * chinês com os dois-pontos largos), e o rótulo que já termina em dois-pontos (húngaro "Működik vele:") não ganha outro.
 */
fun nomeDaPilula(c: Context, rotulo: String, partes: List<String>): String =
    c.getString(R.string.a11y_label_value, rotulo.trimEnd().trimEnd(':', '：').trimEnd(), partes.joinToString(", "))

/** Um bloco "rótulo + pílulas"; cada pílula é uma lista de partes (o grupo e, se é de outra aba, o nome dela), com o OK. */
internal fun ConfigLauncherActivity.blocoDePilulas(rotulo: String, itens: List<Pair<List<String>, () -> Unit>>): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    clipChildren = false; clipToPadding = false
    addView(Estilo.texto(context, Estilo.Papel.LEGENDA, rotulo).apply { setPaddingRelative(dp(8), 0, 0, dp(6)) })
    val linha = WrapRow(context, dp(10), dp(10)).apply { clipChildren = false; clipToPadding = false; setPaddingRelative(dp(4), 0, dp(4), 0) }
    for ((partes, ir) in itens) linha.addView(Estilo.pilula(context).apply {
        addView(Estilo.texto(context, Estilo.Papel.CORPO, partes.joinToString(" · ")).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        // Nome no nó da pílula, com o rótulo do bloco: só com o texto no filho o TalkBack não lia nada (árvore de
        // acessibilidade da Sala, 03/12/2026; item 593 do checklist). As partes entram separadas por vírgula (o "·" não é lido solto).
        contentDescription = nomeDaPilula(context, rotulo, partes)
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
    if (modoGrupos) {
        // Duas colunas: a seção mora num grupo; o foco sai da pílula antes de o conteúdo ser trocado (mesmo cuidado de baixo).
        val g = grupoDaSecao(aba, titulo)
        grupoAtual = g
        ui.removeCallbacks(trocarAba); ui.removeCallbacks(trocarGrupo)
        itemDoMenu(aba)?.requestFocus()
        ui.removeCallbacks(trocarGrupo)
        mostrarGrupo(g)
        pintarGrupos()
        abaAtual = aba; abaMontada = aba
        conteudo.post {
            val cabeca = secoesDaAba.firstOrNull { it.first == titulo }?.second
            if (cabeca != null) focarSecao(cabeca) else primeiroFocavel(conteudo)?.requestFocus()
        }
        return
    }
    abasAbertas += aba   // levado a um grupo: mostra a aba inteira (o grupo pode estar depois do "Mais ajustes")
    if (aba != abaMontada) {
        abaAtual = aba
        // Mesmo cuidado do [irPara]: o foco sai da pílula ANTES de o conteúdo ser apagado. Sem isso o Android jogava o
        // foco no 1º item visível do menu (a 1ª aba da porta), o ouvinte dele trocava abaAtual e, 140 ms depois, a aba
        // dele abria por cima: Casa > "Painel no navegador · Acesso remoto" voltava para a Casa (caça r31, 03/12/2026).
        mostrarAbasDoUso()   // o menu já é o da porta do destino: o item [aba] fica visível e pode receber o foco
        itemDoMenu(aba)?.requestFocus()
        ui.removeCallbacks(trocarAba)
        mostrarAba(aba)
        itensMenu.forEachIndexed { j, t -> pintarItemMenu(t, foco = false, escolhido = j == abaAtual) }
    }
    conteudo.post {
        val cabeca = secoesDaAba.firstOrNull { it.first == titulo }?.second
        if (cabeca != null) focarSecao(cabeca) else primeiroFocavel(conteudo)?.requestFocus()
    }
}
