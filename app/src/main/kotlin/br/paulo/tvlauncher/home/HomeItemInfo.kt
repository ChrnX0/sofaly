package br.paulo.tvlauncher.home

import br.paulo.tvlauncher.nomeDe
import br.paulo.tvlauncher.icCruz
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.MainActivity
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.player.BarraTempo
import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.player.Programa

/** O que um item da cruz diz: o pacote por trás dele, a vitrine do app, o "Continuar" de cada mundo e as linhas do canal de TV. Saiu de HomeMotion.kt em 08/12/2026 sem mudar nada. */

/** O pacote por trás de um item da cruz ("app:", "c:jogo:", "c:midia:"), ou null (atalhos nossos). */
internal fun MainActivity.pacoteDoItem(id0: String): String? = id0.removePrefix(PREFIXO_CONTINUAR).let { id -> when {
    id.startsWith("app:") -> id.removePrefix("app:")
    id.startsWith("c:jogo:") -> id.removePrefix("c:jogo:")
    id.startsWith("c:midia:") -> id.removePrefix("c:midia:")
    id.startsWith("card:") -> id.removePrefix("card:").toLongOrNull()?.let { n -> deFora.apps.firstOrNull { it.id == n }?.pacote }
    else -> null
} }

/** Proposta B (AppShowcase): com um app escolhido que tem cartões, a vitrine dele; qualquer outro item, nada. */
internal fun MainActivity.vitrineDoItem(item: HomeCruz.Item) {
    val v = deFora.vitrine ?: return
    val p = pacoteDoItem(item.id) ?: return v.esconder()
    v.mostrar(p, nomeDe(p), AppChannels.doApp(deFora.apps, p).take(AppChannels.MAX_VITRINE), item.icone)
}


/**
 * O "Continuar" de um mundo (Paulo, 21/11/2026: "cada categoria recebe um continuar como primeiro item"): a última coisa
 * daquele mundo, com o nome "Continuar", o que é + o título embaixo, a barra de progresso e a mesma ação (OK continua
 * de onde parou). Segurar OK: os outros recentes do mundo e, se o item tinha, as opções dele. null = nada recente.
 */
internal fun MainActivity.itemContinuar(k: CruzLogica.Categoria, lista: List<Pair<Long, HomeCruz.Item>>): HomeCruz.Item? {
    val ordem = CruzLogica.recentes(lista, HomeConstants.CONTINUAR_MAX)
    val r = ordem.firstOrNull() ?: return null
    val outros = ordem.drop(1)
    val menu: (() -> Unit)? = if (outros.isEmpty() && r.opcoes == null) null else ({
        val rotulos = outros.map { o -> listOfNotNull(o.nome, o.sub.lineSequence().firstOrNull()?.takeIf { it.isNotBlank() }).joinToString(" · ") } +
            listOfNotNull(r.opcoes?.let { getString(R.string.cont_mais_opcoes) })
        menuAberto = Estilo.lista(this, getString(R.string.cruz_continuar), rotulos) { i ->
            if (i < outros.size) outros[i].abrir() else r.opcoes?.invoke()
        }
    })
    return HomeCruz.Item(PREFIXO_CONTINUAR + r.id, getString(R.string.cruz_continuar), CruzLogica.linhas(r.nome, *r.sub.split("\n").toTypedArray()),
        icCruz(PREFIXO_CONTINUAR + k.id, IconeCruz.Tipo.CONTINUAR), r.abrir, opcoes = menu, aoEscolher = r.aoEscolher,
        progresso = r.progresso, situacao = r.situacao)
}

/**
 * Linha de baixo do canal de TV na cruz (Paulo, 18/11/2026: "as informações ali são ótimas, usar da melhor maneira"),
 * uma informação por linha, na ordem em que se lê: o canal; o programa de agora e quanto falta; o próximo e a hora.
 * [comPrograma] = false quando o programa já é o título do item (Continuar). Sem guia, só o canal.
 */
/** O programa no ar e quanto falta ("SP1 · faltam 58 min"); [comPrograma] = false só o quanto falta. */
internal fun MainActivity.linhaAgoraTv(agora: Programa?, ms: Long, comPrograma: Boolean): String {
    val falta = agora?.takeIf { it.fim > ms }?.let { BarraTempo.faltam(this, BarraTempo.duracao(it.fim - ms)) }
    return listOfNotNull(agora?.titulo?.trim()?.takeIf { comPrograma && it.isNotEmpty() }, falta).joinToString(" · ")
}

internal fun MainActivity.linhasTvCruz(u: PlayerArmazem.Ultimo, agora: Programa?, ms: Long, comPrograma: Boolean): String {
    val hora = android.text.format.DateFormat.getTimeFormat(this)
    val canal = if (u.nome.isBlank()) getString(R.string.home_dest_tv, u.numero) else getString(R.string.cruz_tv_canal, u.numero, u.nome.trim())
    val linhaAgora = linhaAgoraTv(agora, ms, comPrograma)
    val depois = u.programas.firstOrNull { it.inicio >= (agora?.fim ?: ms) && it.titulo.isNotBlank() }
        ?.let { getString(R.string.cruz_tv_depois, hora.format(java.util.Date(it.inicio)), it.titulo.trim()) }
    return CruzLogica.linhasTv(canal, linhaAgora, depois)
}
