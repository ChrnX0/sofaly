package br.paulo.tvlauncher.settings

import br.paulo.tvlauncher.safeSummary
import android.os.SystemClock
import android.os.Trace
import android.text.TextUtils
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import br.paulo.tvlauncher.ConfigLauncherActivity
import br.paulo.tvlauncher.EntradasTv
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.LinhaCfg
import br.paulo.tvlauncher.home.IconeCruz
import br.paulo.tvlauncher.network.CasaHA
import br.paulo.tvlauncher.resources.R

/*
 * Configurações em duas colunas (Paulo 15/12/2026, "B + duas colunas"): à esquerda a busca e os 7 grupos de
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
    Grupo.FAMILIA -> IconeCruz.Tipo.SOFA
    Grupo.ROTINA -> IconeCruz.Tipo.DORMIR
    Grupo.CASA -> IconeCruz.Tipo.CASA
    Grupo.SISTEMA -> IconeCruz.Tipo.CONFIG
    Grupo.AJUDA -> IconeCruz.Tipo.AJUDA
}

/** O grupo que uma aba antiga abre por padrão (pedido por EXTRA_ABA, estado salvo antigo, linha sem dono conhecido). */
internal fun grupoPadraoDaAba(aba: Int): Grupo = when (aba) {
    0 -> Grupo.TELA_INICIAL
    1 -> Grupo.ASSISTIR
    2 -> Grupo.FAMILIA
    3 -> Grupo.ROTINA
    4, 5 -> Grupo.CASA
    7 -> Grupo.AJUDA
    else -> Grupo.SISTEMA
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

/**
 * Que abas têm linhas de cada grupo; a aba de origem dele ([grupoPadraoDaAba]) está sempre aqui. Uma tabela fixa, e não o
 * índice da busca: montar o índice monta as 9 abas fora da tela, e isso segurava cerca de meio segundo toda abertura das
 * Configurações (Sala, v515317, 24/12/2026). ConfigIndiceUmaVezTest confere a tabela com as linhas de verdade; uma linha
 * que escape dela não some, fica no grupo da aba onde nasce ([grupoNaAba]).
 */
fun abasDoGrupo(g: Grupo): List<Int> = when (g) {
    Grupo.TELA_INICIAL -> listOf(0, 1, 6)
    Grupo.ASSISTIR -> listOf(0, 1, 3)   // 0: "Entradas HDMI", só em TV com entrada
    Grupo.FAMILIA -> listOf(2)
    Grupo.ROTINA -> listOf(0, 2, 3, 8)   // 8: avisos da casa, só com o Home Assistant
    Grupo.CASA -> listOf(2, 4, 5, 6, 8)
    Grupo.SISTEMA -> listOf(3, 6, 8)
    Grupo.AJUDA -> listOf(7)
}

/**
 * As abas de [abasDoGrupo] que têm linha do grupo NESTA TV. Cada aba a mais custa de 50 a 150 ms na Sala: num Chromecast,
 * que não tem entrada HDMI, Assistir montava a de Aparência inteira para não aproveitar nada (v515535, 25/12/2026).
 */
fun ConfigLauncherActivity.abasNestaTv(g: Grupo): List<Int> = abasDoGrupo(g).filterNot {
    (g == Grupo.ASSISTIR && it == 0 && !EntradasTv.existe(this)) || (g == Grupo.ROTINA && it == 8 && !CasaHA.configurado(this))
}

/**
 * O grupo [g] de uma linha, visto da [aba] onde ela nasce: se ele não monta essa aba, a linha fica no grupo da aba. Sem
 * isso ela sairia de um grupo sem entrar no outro: o assunto "Serviços de filmes e séries" da Ajuda tem o nome de um
 * ajuste de Assistir e não aparecia em nenhum dos dois.
 */
internal fun ConfigLauncherActivity.grupoNaAba(g: Grupo?, aba: Int): Grupo = g?.takeIf { aba in abasNestaTv(it) } ?: grupoPadraoDaAba(aba)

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

/** Um grupo já montado e fora da tela, para voltar a ele sem montar de novo. [em] = quando começou a ser montado. */
internal class GrupoPronto(val vistas: List<View>, val secoes: List<Pair<String, TextView>>, val abasG: List<Int>, val em: Long)

/**
 * A montagem de um grupo, em passos: uma aba por vez numa [coluna] fora da tela e, no fim, os arremates. Montar tudo de uma
 * vez segurava a thread da tela de 190 a 450 ms a cada grupo (Sala, v502711, 16/12/2026); entre um passo e outro as teclas
 * e o desenho andam.
 */
internal class MontagemGrupo(val g: Grupo, val abasG: List<Int>, val coluna: LinearLayout) {
    val em = SystemClock.elapsedRealtime()
    var passo = 0
    var pronta = false
    val secoes = ArrayList<Pair<String, TextView>>()
    val vistos = HashSet<String>()
    val abaDe = HashMap<View, Int>()   // de que aba veio cada cabeçalho de seção (para o "Conversa com")
}

/** Quanto tempo um grupo guardado ainda vale: depois disso monta de novo (estado do painel, da conta, da atualização...). */
private const val GRUPO_VALE_MS = 60_000L

/**
 * Esquece os grupos guardados. Eles só servem para passear pelo menu: quem entra nas opções pode mudar uma linha que
 * aparece (ou muda de valor) em outro grupo, então dali em diante todos são montados de novo, como sempre foi.
 */
internal fun ConfigLauncherActivity.esquecerGrupos() {
    gruposProntos.clear()
    montagens.clear()
    montagem = null
    grupoMexido = true
}

/** Mostra o grupo [g] já, terminando os passos que faltarem (quem entra nas opções ou chega pela busca não espera). */
internal fun ConfigLauncherActivity.mostrarGrupo(g: Grupo) { while (!andarGrupo(g)) { /* mais um passo */ } }

/** Um passo para mostrar o grupo [g]; true = já está na tela. */
internal fun ConfigLauncherActivity.andarGrupo(g: Grupo): Boolean {
    gruposProntos.remove(g)?.let { p ->
        if (SystemClock.elapsedRealtime() - p.em < GRUPO_VALE_MS) { porGrupoNaTela(g, p); return true }
    }
    // Quem passou adiante no meio continua daqui na volta: jogar os passos fora fazia cada passada rápida pelo menu montar
    // tudo de novo, sem nunca terminar (Sala, v515535, 25/12/2026: 150 ms em todas as passadas).
    val m = montagens[g]?.takeIf { SystemClock.elapsedRealtime() - it.em < GRUPO_VALE_MS } ?: comecarGrupo(g).also { montagens[g] = it }
    montagem = m
    if (m.pronta) {
        val vistas = (0 until m.coluna.childCount).map { m.coluna.getChildAt(it) }
        m.coluna.removeAllViews()
        porGrupoNaTela(g, GrupoPronto(vistas, m.secoes, m.abasG, m.em))
        return true
    }
    montandoGrupo = true
    try {
        if (m.passo < m.abasG.size) montarAbaDoGrupo(m, m.abasG[m.passo++]) else { arrematarGrupo(m); m.pronta = true }
    } finally { montandoGrupo = false }
    return false
}

private fun ConfigLauncherActivity.comecarGrupo(g: Grupo): MontagemGrupo {
    val coluna = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    coluna.addView(Estilo.texto(this, Estilo.Papel.TITULO, getString(g.titulo)).apply { setPaddingRelative(dp(8), dp(4), 0, 0) })
    coluna.addView(Estilo.texto(this, Estilo.Papel.LEGENDA, getString(g.detalhe)).apply { setPaddingRelative(dp(8), dp(6), 0, dp(12)) })
    return MontagemGrupo(g, abasNestaTv(g), coluna)
}

/** Troca o conteúdo da direita pelo grupo [p]; o que estava lá fica guardado se ninguém entrou nas opções. */
private fun ConfigLauncherActivity.porGrupoNaTela(g: Grupo, p: GrupoPronto) {
    val antes = grupoMontado
    if (antes != null && antes != g && !grupoMexido && abaMontada != ConfigLauncherActivity.BUSCA)
        gruposProntos[antes] = GrupoPronto((0 until conteudo.childCount).map { conteudo.getChildAt(it) }, ArrayList(secoesDaAba), abasNestaTv(antes), grupoPintadoEm)
    montagens.remove(g)
    montagem = null
    grupoMexido = false
    grupoMontado = g
    grupoPintadoEm = p.em
    conteudo.removeAllViews()
    rolagem.scrollTo(0, 0)
    p.vistas.forEach { conteudo.addView(it) }
    secoesDaAba.clear()
    secoesDaAba += p.secoes
    // A aba pedida (EXTRA_ABA, estado salvo) fica a atual quando é deste grupo; senão, a 1ª aba dele.
    (abaAtual.takeIf { it in p.abasG } ?: p.abasG.firstOrNull())?.let { abaAtual = it; abaMontada = it }
}

/** Monta a aba [t] na coluna do grupo e tira dela as linhas dos outros grupos. */
private fun ConfigLauncherActivity.montarAbaDoGrupo(m: MontagemGrupo, t: Int) {
    val g = m.g
    val coluna = m.coluna
    val titulos = grupoDoTituloNaTela()
    val tambemNaAba = titulosTambemNaAba()
    val inicio = coluna.childCount
    val secoesAntes = m.secoes.size
    Trace.beginSection("cfg:grupo:aba$t")
    abaEmMontagem = t
    try { abas[t].montar(coluna) } catch (e: Exception) { Log.w(TAG_GRUPOS, "aba $t no grupo $g: ${e.safeSummary()}") }
    finally { abaEmMontagem = -1; Trace.endSection() }
    for (k in secoesAntes until m.secoes.size) m.abaDe[m.secoes[k].second] = t
    val filhos = (inicio until coluna.childCount).map { coluna.getChildAt(it) }
    val manter = HashSet<View>()
    val vistosAntes = HashSet(m.vistos)   // só repete o que veio de OUTRA aba: duas linhas com o mesmo título na mesma aba ficam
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
        var gv = grupoNaAba(grupoDaView(v, titulos) ?: atual, t)
        val nome = tituloDaView(v)
        // Porta com grupo próprio que também fica no grupo da aba (Extras em Sistema): conta como da aba.
        if (nome != null && nome in tambemNaAba) gv = grupoPadraoDaAba(t).takeIf { it == g } ?: gv
        atual = gv
        if (gv != g) continue
        if (nome != null && nome in vistosAntes) continue   // a mesma linha em duas abas: fica uma só
        if (nome != null) m.vistos += nome
        cabecalho?.let { manter += it; cabecalho = null }
        manter += v
    }
    filhos.filter { it !in manter }.forEach { coluna.removeView(it) }
}

/** O último passo: cartões recolhíveis, "Conversa com" e a ajuda no fim. */
private fun ConfigLauncherActivity.arrematarGrupo(m: MontagemGrupo) {
    m.secoes.retainAll { it.second.parent === m.coluna }
    if (m.g == Grupo.TELA_INICIAL) agruparCartoes(m.coluna)
    montarConversasDoGrupo(m)
    // "Ajuda desta aba" no fim, como no modo abas: o assunto da aba que é a casa do grupo (a atual, se for dele).
    (abaAtual.takeIf { it in m.abasG && grupoPadraoDaAba(it) == m.g } ?: m.abasG.firstOrNull { grupoPadraoDaAba(it) == m.g })
        ?.let { linhaAjudaDaAba(it, m.coluna) }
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
    try { abas[aba].montar(fora) } catch (e: Exception) { Log.w(TAG_GRUPOS, "seção $titulo da aba $aba: ${e.safeSummary()}") }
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
    return grupoNaAba(grupo, aba).also { gruposDasSecoes[chave] = it }
}

/** O "Conversa com" no modo grupos: a pílula leva o nome do grupo de destino quando ele é outro. */
private fun ConfigLauncherActivity.montarConversasDoGrupo(m: MontagemGrupo) {
    val coluna = m.coluna
    for (n in m.secoes.indices.reversed()) {
        val (titulo, cabeca) = m.secoes[n]
        val aba = m.abaDe[cabeca] ?: continue
        val alvos = relacionados(aba, titulo)
        if (alvos.isEmpty()) continue
        val fim = m.secoes.getOrNull(n + 1)?.let { coluna.indexOfChild(it.second) } ?: coluna.childCount
        if (coluna.indexOfChild(cabeca) < 0 || fim < 0) continue
        val bloco = blocoDePilulas(getString(R.string.cfg_related_label), alvos.map { (a, t) ->
            val destino = grupoDaSecao(a, t)
            (if (destino == m.g) listOf(t) else listOf(t, getString(destino.titulo))) to { irParaSecao(a, t) }
        })
        coluna.addView(bloco, fim, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4); bottomMargin = dp(8) })
    }
}

/**
 * Cartões B (Paulo 15/12/2026): os cartões da tela inicial viram um cabeçalho que se abre no lugar,
 * "Cartões da tela inicial · N de M ligados ▾" (Hick: 7 chaves parecidas no meio da lista viravam ruído).
 */
private fun ConfigLauncherActivity.agruparCartoes(coluna: LinearLayout) {
    val cartoes = (0 until coluna.childCount).map { coluna.getChildAt(it) }.filter {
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
    val pos = coluna.indexOfChild(cartoes.first())
    coluna.addView(cab, pos)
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
