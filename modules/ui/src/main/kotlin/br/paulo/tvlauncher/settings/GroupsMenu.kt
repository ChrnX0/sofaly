package br.paulo.tvlauncher.settings

import android.text.TextUtils
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import br.paulo.tvlauncher.ConfigLauncherActivity
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.LinhaCfg
import br.paulo.tvlauncher.home.IconeCruz
import br.paulo.tvlauncher.resources.R

/*
 * Configurações em duas colunas (Paulo 15/12/2026, "B + duas colunas"): à esquerda a busca e os 11 grupos de
 * [ConfigGroups] em 3 blocos (Dia a dia, A casa, Manutenção); à direita as linhas do grupo escolhido.
 *
 * Porquê: 9 abas técnicas + portas obrigavam a saber ONDE mora cada ajuste (Hick: escolher entre 9 nomes abstratos).
 * Para quê: quem procura "a noite" ou "as crianças" acha pelo assunto da casa, em um passo.
 * Como: as abas continuam montando as linhas (nada some da TV e a busca segue igual); o grupo monta as abas que têm
 * linhas dele e tira as dos outros grupos, pela mesma tabela que o ConfigGroupsTest confere (cada linha num grupo).
 * Painel ao lado, guiado e modo Simples ficam como eram.
 */

private const val TAG_GRUPOS = "ConfigGrupos"

/** Ícone de cada grupo no menu (os mesmos azulejos da cruz). */
private fun iconeDoGrupo(g: Grupo): IconeCruz.Tipo = when (g) {
    Grupo.TELA_INICIAL -> IconeCruz.Tipo.APLICATIVOS
    Grupo.ASSISTIR -> IconeCruz.Tipo.TV
    Grupo.CRIANCAS -> IconeCruz.Tipo.SOFA
    Grupo.VISITAS -> IconeCruz.Tipo.CENTRAL
    Grupo.NOITE -> IconeCruz.Tipo.DORMIR
    Grupo.AVISOS -> IconeCruz.Tipo.DESPERTADOR
    Grupo.CASA_CONECTADA -> IconeCruz.Tipo.CASA
    Grupo.CELULAR -> IconeCruz.Tipo.PAINEL
    Grupo.SISTEMA -> IconeCruz.Tipo.CONFIG
    Grupo.AJUDA -> IconeCruz.Tipo.AJUDA
    Grupo.AVANCADO -> IconeCruz.Tipo.AJUSTE
}

/** O grupo que uma aba antiga abre por padrão (pedido por EXTRA_ABA, estado salvo antigo, linha sem dono conhecido). */
internal fun grupoPadraoDaAba(aba: Int): Grupo = when (aba) {
    0 -> Grupo.TELA_INICIAL
    1 -> Grupo.ASSISTIR
    2 -> Grupo.CRIANCAS
    3 -> Grupo.NOITE
    4 -> Grupo.CASA_CONECTADA
    5 -> Grupo.CELULAR
    6 -> Grupo.SISTEMA
    7 -> Grupo.AJUDA
    else -> Grupo.AVANCADO
}

/** Título da linha na língua da TV -> grupo. Montado uma vez, das mesmas tabelas que o ConfigGroupsTest confere. */
internal fun ConfigLauncherActivity.grupoDoTituloNaTela(): Map<String, Grupo> {
    mapaTitulos?.let { return it }
    val m = HashMap<String, Grupo>()
    ConfigGroups.POR_TITULO.forEach { (nome, g) ->
        val id = resources.getIdentifier(nome, "string", packageName)
        if (id != 0) runCatching { getString(id) }.getOrNull()?.let { t -> m.putIfAbsent(t.trim(), g) }
    }
    Extras.Chave.entries.forEach { k ->
        val g = ConfigGroups.grupoDaChave(k.name) ?: return@forEach
        m.putIfAbsent(Extras.titleAndDetail(Extras.label(this, k)).first.trim(), g)
    }
    mapaTitulos = m
    return m
}

/** Que abas têm linhas de cada grupo (pelo índice da busca) mais a aba de origem do grupo. */
private fun ConfigLauncherActivity.abasDoGrupo(g: Grupo): List<Int> {
    val porGrupo = abasPorGrupo ?: HashMap<Grupo, MutableSet<Int>>().also { mapa ->
        val titulos = grupoDoTituloNaTela()
        runCatching { indiceDosAjustes() }.getOrDefault(emptyList()).forEach { e ->
            val gr = titulos[e.titulo.trim()] ?: return@forEach
            mapa.getOrPut(gr) { sortedSetOf() } += e.aba
        }
        abasPorGrupo = mapa
    }
    val padrao = abas.indices.filter { grupoPadraoDaAba(it) == g }
    return ((porGrupo[g] ?: emptySet()) + padrao).filter { it in abas.indices }.distinct().sorted()
}

/**
 * O grupo de uma linha montada: pela chave do Extras, pelo título, ou null (fica com a vizinha de cima). Um texto solto só
 * decide quando é a própria linha: dentro de um cartão, o rótulo de um "rótulo: valor" pode repetir o título de um ajuste
 * de outro grupo (o "PIN" do "Como funciona" da Família é também a linha do PIN em Celular) e levava o cartão inteiro.
 */
private fun ConfigLauncherActivity.grupoDaView(v: View, titulos: Map<String, Grupo>, raiz: Boolean = true): Grupo? {
    (v.tag as? String)?.takeIf { it.startsWith("extra:") }?.let { return ConfigGroups.grupoDaChave(it.removePrefix("extra:")) }
    if (v is LinhaCfg) return titulos[v.tituloTexto.trim()]
    if (v is ViewGroup) for (i in 0 until v.childCount) grupoDaView(v.getChildAt(i), titulos, raiz = false)?.let { return it }
    if (v is TextView && raiz) return titulos[v.text.toString().trim()]
    return null
}

/** Títulos (na língua da TV) das portas que também ficam no grupo da aba onde aparecem. */
private fun ConfigLauncherActivity.titulosTambemNaAba(): Set<String> =
    ConfigGroups.TAMBEM_NO_GRUPO_DA_ABA.mapNotNull { nome ->
        val id = resources.getIdentifier(nome, "string", packageName)
        if (id == 0) null else runCatching { getString(id).trim() }.getOrNull()
    }.toSet()

private fun tituloDaView(v: View): String? = when (v) {
    is LinhaCfg -> v.tituloTexto.trim()
    else -> null
}

/** Monta à direita as linhas do grupo [g], vindas de todas as abas que têm alguma linha dele. */
internal fun ConfigLauncherActivity.mostrarGrupo(g: Grupo) {
    grupoMontado = g
    conteudo.removeAllViews()
    rolagem.scrollTo(0, 0)
    conteudo.addView(Estilo.texto(this, Estilo.Papel.TITULO, getString(g.titulo)).apply { setPaddingRelative(dp(8), dp(4), 0, 0) })
    conteudo.addView(Estilo.texto(this, Estilo.Papel.LEGENDA, getString(g.detalhe)).apply { setPaddingRelative(dp(8), dp(6), 0, dp(12)) })
    secoesDaAba.clear()
    val titulos = grupoDoTituloNaTela()
    val vistos = HashSet<String>()
    val tambemNaAba = titulosTambemNaAba()
    val abasG = abasDoGrupo(g)
    val abaDe = HashMap<View, Int>()   // de que aba veio cada cabeçalho de seção (para o "Conversa com")
    montandoGrupo = true
    try {
        for (t in abasG) {
            val inicio = conteudo.childCount
            val secoesAntes = secoesDaAba.size
            abaMontada = t
            try { abas[t].montar(conteudo) } catch (e: Exception) { Log.w(TAG_GRUPOS, "aba $t no grupo $g: ${e.message}") }
            for (k in secoesAntes until secoesDaAba.size) abaDe[secoesDaAba[k].second] = t
            val filhos = (inicio until conteudo.childCount).map { conteudo.getChildAt(it) }
            val manter = HashSet<View>()
            val vistosAntes = HashSet(vistos)   // só repete o que veio de OUTRA aba: duas linhas com o mesmo título na mesma aba ficam
            var cabecalho: View? = null
            var atual: Grupo? = null
            for ((i, v) in filhos.withIndex()) {
                if (v.tag == "secao") {
                    cabecalho = v
                    // Seção nova começa do zero: vale o grupo da primeira linha dela que diz o seu (como grupoDaSecao), senão
                    // o da aba. Sem isso o cartão "Como funciona" da Família herdava o Mural de cima (Avisos) e sumia de Crianças.
                    atual = filhos.drop(i + 1).takeWhile { it.tag != "secao" }.firstNotNullOfOrNull { grupoDaView(it, titulos) }
                        ?: grupoPadraoDaAba(t)
                    continue
                }
                var gv = grupoDaView(v, titulos) ?: atual ?: grupoPadraoDaAba(t)
                val nome = tituloDaView(v)
                // Porta com grupo próprio que também fica no grupo da aba (Extras em Sistema): conta como da aba.
                if (nome != null && nome in tambemNaAba) gv = grupoPadraoDaAba(t).takeIf { it == g } ?: gv
                atual = gv
                if (gv != g) continue
                if (nome != null && nome in vistosAntes) continue   // a mesma linha em duas abas: fica uma só
                if (nome != null) vistos += nome
                cabecalho?.let { manter += it; cabecalho = null }
                manter += v
            }
            filhos.filter { it !in manter }.forEach { conteudo.removeView(it) }
        }
    } finally { montandoGrupo = false }
    secoesDaAba.retainAll { it.second.parent === conteudo }
    // A aba pedida (EXTRA_ABA, estado salvo) fica a atual quando é deste grupo; senão, a 1ª aba dele.
    (abaAtual.takeIf { it in abasG } ?: abasG.firstOrNull())?.let { abaAtual = it; abaMontada = it }
    if (g == Grupo.TELA_INICIAL) agruparCartoes()
    montarConversasDoGrupo(g, abaDe)
    // "Ajuda desta aba" no fim, como no modo abas: o assunto da aba que é a casa do grupo (a atual, se for dele).
    (abaAtual.takeIf { grupoPadraoDaAba(it) == g } ?: abasG.firstOrNull { grupoPadraoDaAba(it) == g })
        ?.let { linhaAjudaDaAba(it) }
}

/**
 * O grupo onde mora a seção [titulo] da aba [aba]: o da primeira linha depois do cabeçalho dela. Monta a aba fora da
 * tela uma vez (como o índice da busca) e guarda a resposta.
 */
internal fun ConfigLauncherActivity.grupoDaSecao(aba: Int, titulo: String): Grupo {
    val chave = "$aba|$titulo"
    gruposDasSecoes[chave]?.let { return it }
    val titulos = grupoDoTituloNaTela()
    val fora = LinearLayout(this)
    val antes = indexando
    val tamanho = indiceMontando.size
    indexando = aba
    try { abas[aba].montar(fora) } catch (e: Exception) { Log.w(TAG_GRUPOS, "seção $titulo da aba $aba: ${e.message}") }
    finally {
        indexando = antes
        while (indiceMontando.size > tamanho) indiceMontando.removeAt(indiceMontando.size - 1)   // o índice da busca não muda
    }
    var achou = false
    var grupo: Grupo? = null
    for (i in 0 until fora.childCount) {
        val v = fora.getChildAt(i)
        if (v.tag == "secao") {
            if (achou) break
            achou = (v as? TextView)?.text?.toString()?.trim().equals(titulo.trim(), ignoreCase = true)
            continue
        }
        if (achou) grupoDaView(v, titulos)?.let { grupo = it }
        if (grupo != null) break
    }
    return (grupo ?: grupoPadraoDaAba(aba)).also { gruposDasSecoes[chave] = it }
}

/** O "Conversa com" no modo grupos: a pílula leva o nome do grupo de destino quando ele é outro. */
private fun ConfigLauncherActivity.montarConversasDoGrupo(g: Grupo, abaDe: Map<View, Int>) {
    for (n in secoesDaAba.indices.reversed()) {
        val (titulo, cabeca) = secoesDaAba[n]
        val aba = abaDe[cabeca] ?: continue
        val alvos = relacionados(aba, titulo)
        if (alvos.isEmpty()) continue
        val fim = secoesDaAba.getOrNull(n + 1)?.let { conteudo.indexOfChild(it.second) } ?: conteudo.childCount
        if (conteudo.indexOfChild(cabeca) < 0 || fim < 0) continue
        val bloco = blocoDePilulas(getString(R.string.cfg_related_label), alvos.map { (a, t) ->
            val destino = grupoDaSecao(a, t)
            (if (destino == g) listOf(t) else listOf(t, getString(destino.titulo))) to { irParaSecao(a, t) }
        })
        conteudo.addView(bloco, fim, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4); bottomMargin = dp(8) })
    }
}

/**
 * Cartões B (Paulo 15/12/2026): os cartões da tela inicial viram um cabeçalho que se abre no lugar,
 * "Cartões da tela inicial · N de M ligados ▾" (Hick: 7 chaves parecidas no meio da lista viravam ruído).
 */
private fun ConfigLauncherActivity.agruparCartoes() {
    val cartoes = (0 until conteudo.childCount).map { conteudo.getChildAt(it) }.filter {
        val tag = it.tag as? String ?: return@filter false
        tag.startsWith("extra:CARTAO_") || tag == "extra:CARD_JOGOS"
    }
    if (cartoes.size < 2) return
    val ligados = cartoes.count { (it as? LinhaCfg)?.estaLigado == true }
    var aberto = cartoesAbertos
    val cab = LinhaCfg(this, focavel = true)
    // Conta de novo a cada pintura: antes o "N de M ligados" era fixado ao abrir o grupo e ficava errado depois de ligar
    // ou desligar um cartão ali mesmo (a linha do cartão muda, o cabeçalho não).
    fun pintar() {
        val ligados = cartoes.count { (it as? LinhaCfg)?.estaLigado == true }
        cab.montarLinha(getString(R.string.cfgg_cartoes, ligados, cartoes.size) + if (aberto) "  ▴" else "  ▾", "")
        cab.expandido = aberto
        cartoes.forEach { it.visibility = if (aberto) View.VISIBLE else View.GONE }
    }
    cab.tag = "cartoes"
    cab.setOnClickListener { aberto = !aberto; cartoesAbertos = aberto; pintar() }
    val pos = conteudo.indexOfChild(cartoes.first())
    conteudo.addView(cab, pos)
    cartoes.forEach { (it as? LinhaCfg)?.aoMudarChave = { pintar() } }
    cartoes.forEach { it.setPaddingRelative(it.paddingStart + dp(24), it.paddingTop, it.paddingEnd, it.paddingBottom) }
    pintar()
}

/** O item do menu que leva à aba [aba]: no modo de grupos, o grupo aberto. */
fun ConfigLauncherActivity.itemDoMenu(aba: Int): View? =
    if (modoGrupos) itensGrupo[grupoAtual] else itensMenu.getOrNull(aba)

internal fun ConfigLauncherActivity.pintarGrupos() {
    itensGrupo.forEach { (g, t) -> pintarItemMenu(t, foco = t.hasFocus(), escolhido = g == grupoAtual && abaMontada != ConfigLauncherActivity.BUSCA) }
}

/** Menu da esquerda dos grupos: 3 blocos com título pequeno e os grupos de cada um. */
internal fun ConfigLauncherActivity.montarMenuDosGrupos(menu: LinearLayout) {
    itensGrupo.clear()
    Bloco.entries.forEach { b ->
        menu.addView(Estilo.texto(this, Estilo.Papel.LEGENDA, getString(b.titulo)).apply {
            setPaddingRelative(dp(20), dp(14), dp(20), dp(4)); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        })
        Grupo.entries.filter { it.bloco == b }.forEach { g ->
            menu.addView(itemDoGrupo(g), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(4) })
        }
    }
}

private fun ConfigLauncherActivity.itemDoGrupo(g: Grupo): TextView = TextView(this).apply {
    text = getString(g.titulo)
    Estilo.aplicar(this, Estilo.Papel.CORPO)
    setPaddingRelative(dp(20), dp(11), dp(20), dp(11))
    minimumHeight = dp(48); gravity = Gravity.CENTER_VERTICAL
    maxLines = 3; ellipsize = TextUtils.TruncateAt.END
    isFocusable = true; isClickable = true; Estilo.comoBotao(this)
    val icone = dp(28)
    setCompoundDrawablesRelative(iconeDoMenu(iconeDoGrupo(g)).apply { setBounds(0, 0, icone, icone) }, null, null, null)
    compoundDrawablePadding = dp(10)
    itensGrupo[g] = this
    pintarItemMenu(this, foco = false, escolhido = g == grupoAtual)
    setOnFocusChangeListener { v, temFoco ->
        if (temFoco && (grupoAtual != g || grupoMontado != g)) {
            grupoAtual = g
            ui.removeCallbacks(trocarAba); ui.removeCallbacks(trocarGrupo)
            ui.postDelayed(trocarGrupo, 140)   // descer o menu rápido não monta todos os grupos no caminho
        }
        pintarGrupos()
        if (temFoco) mostrarDica(noMenu = true)
        v.animate().scaleX(if (temFoco) Estilo.ESCALA_LINHA else 1f).scaleY(if (temFoco) Estilo.ESCALA_LINHA else 1f)
            .setDuration(Estilo.FOCO_MS).start()
    }
    setOnClickListener { entrarNoConteudo() }
    Estilo.semPartirPalavra(this)
}
