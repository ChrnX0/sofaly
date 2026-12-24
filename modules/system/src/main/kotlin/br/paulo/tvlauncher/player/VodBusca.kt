package br.paulo.tvlauncher.player

import br.paulo.tvlauncher.mcp.ComandosIa

/**
 * Filmes e Séries no catálogo de ações (14/11/2026, ideia 60): "põe Duna", "continua o que eu estava vendo", "põe o
 * próximo episódio", "o que eu estava vendo?". A parte pura (sem Android, VodBuscaTest): achar o título nas listas da
 * TV e escolher o que tocar. A parte Android (ler o disco, baixar a ficha da série, abrir o player) é o [VodTv].
 *
 * As listas que chegam aqui JÁ vêm só com as categorias visíveis (VodFiltro: adultas, escondidas e controle parental,
 * as mesmas travas das telas Filmes e Séries). Título bloqueado vira "não achei": não dizemos que ele existe.
 */
object VodBusca {
    const val MAX_RECENTES = 5

    /** O que abrir no player (VodActivity). [episodio] e [serieChave] só nas séries (para gravar o último aberto). */
    class Alvo(
        val tipo: String, val fonteId: String, val id: String, val extensao: String, val titulo: String,
        val doComeco: Boolean, val serieChave: String = "", val episodio: Episodio? = null,
    )

    /** Um título do Continuar a tirar: [chave] do filme (posições) ou da série (últimos episódios). */
    class NoContinuar(val chave: String, val serie: Boolean, val titulo: String)

    /** O que a TV tem. [ficha] baixa a lista de episódios de uma série (rede): só é chamada quando precisa. */
    class Dados(
        val filmes: List<Filme>, val series: List<Serie>, val posicoes: Map<String, Posicao>,
        val ultimos: Map<String, UltimoEpisodio>, val ficha: (Serie) -> FichaSerie?,
    )

    sealed class Item(val quando: Long) {
        class DeFilme(val filme: Filme, quando: Long) : Item(quando)
        class DeSerie(val serie: Serie, quando: Long) : Item(quando)
    }

    /**
     * O título que mais combina com [termo] (todas as palavras, sem acento; a regra da busca das telas). Desempate:
     * nome igual, depois nome que começa com o termo, depois o visto mais recentemente, depois o nome mais curto.
     */
    fun achar(termo: String, d: Dados, soSeries: Boolean = false): Item? {
        val t = PlayerFiltro.normalizar(termo)
        if (t.isEmpty()) return null
        val itens = (if (soSeries) emptyList() else Vod.buscar(d.filmes, termo).map { Item.DeFilme(it, d.posicoes[it.chave]?.quando ?: 0) }) +
            Series.buscar(d.series, termo).map { Item.DeSerie(it, d.ultimos[it.chave]?.quando ?: 0) }
        fun nome(i: Item) = when (i) { is Item.DeFilme -> i.filme.nome; is Item.DeSerie -> i.serie.nome }
        fun nivel(i: Item): Int { val n = Vod.chaveNome(nome(i)); return if (n == t) 0 else if (n.startsWith(t)) 1 else 2 }
        return itens.minWithOrNull(compareBy<Item>({ nivel(it) }, { -it.quando }, { Vod.nomeLimpo(nome(it)).length }))
    }

    /** Os vistos por último: filmes com 1 min ou mais (ou até o fim) e séries com episódio aberto, do mais novo ao mais velho. */
    fun recentes(d: Dados, max: Int = MAX_RECENTES): List<Item> {
        val filmes = d.filmes.mapNotNull { f -> d.posicoes[f.chave]?.takeIf { Vod.assistido(it) }?.let { Item.DeFilme(f, it.quando) } }
        val series = d.series.mapNotNull { s -> d.ultimos[s.chave]?.let { Item.DeSerie(s, it.quando) } }
        return (filmes + series).sortedByDescending { it.quando }.take(max)
    }

    /** "Duna" ou "Ruptura (T2 E3)": uma linha da resposta do "o que eu estava vendo". */
    fun rotulo(i: Item, d: Dados): String = when (i) {
        is Item.DeFilme -> Vod.nomeLimpo(i.filme.nome)
        is Item.DeSerie -> Vod.nomeLimpo(i.serie.nome) + (d.ultimos[i.serie.chave]?.let { " (T${it.temporada} E${it.numero})" } ?: "")
    }

    fun alvoFilme(f: Filme): Alvo =
        Alvo(Vod.TYPE_MOVIE, f.fonteId, f.id, f.extensao, Vod.nomeLimpo(f.nome), doComeco = false)

    fun alvoEpisodio(s: Serie, ep: Episodio, doComeco: Boolean): Alvo =
        Alvo(Vod.TYPE_EPISODE, s.fonteId, ep.id, ep.extensao, "${Vod.nomeLimpo(s.nome)} · ${ep.rotulo}", doComeco, s.chave, ep)

    /**
     * Troca as ações de Filmes e Séries do plano pelas resolvidas (com [Alvo]) ou as recusa com o motivo. [frase] monta
     * o texto do "o que eu estava vendo" a partir dos rótulos (vazio = nada visto); é do lado Android (idioma da TV).
     */
    fun resolver(plano: ComandosIa.Plano, d: Dados?, frase: (List<String>) -> String): ComandosIa.Plano {
        if (plano.acoes.none { ehVod(it) }) return plano
        val acoes = ArrayList<ComandosIa.Acao>()
        val recusadas = ArrayList(plano.recusadas)
        for (a in plano.acoes) {
            if (!ehVod(a)) { acoes += a; continue }
            val tipo = when (a) {
                is ComandosIa.Acao.TocarTitulo -> "tocar_titulo"; is ComandosIa.Acao.Continuar -> "continuar"
                is ComandosIa.Acao.ProximoEpisodio -> "proximo_episodio"; is ComandosIa.Acao.TirarDoContinuar -> "tirar_do_continuar"
                else -> "o_que_estava_vendo"
            }
            if (d == null || (d.filmes.isEmpty() && d.series.isEmpty())) {
                recusadas += "$tipo: a TV ainda não tem a lista de Filmes e Séries guardada (abra Filmes ou Séries uma vez)"; continue
            }
            when (a) {
                is ComandosIa.Acao.OQueEstavaVendo -> acoes += ComandosIa.Acao.OQueEstavaVendo(frase(recentes(d).map { rotulo(it, d) }))
                is ComandosIa.Acao.TocarTitulo -> {
                    val i = achar(a.pedido, d) ?: run { recusadas += "$tipo: não achei \"${a.pedido.take(40)}\" em Filmes e Séries"; null }
                    if (i != null) continuarItem(i, d)?.let { acoes += ComandosIa.Acao.TocarTitulo(a.pedido, it) }
                        ?: run { recusadas += "$tipo: a série não abriu (sem internet?)" }
                }
                is ComandosIa.Acao.Continuar -> {
                    // Filme visto até o fim não é "o que eu estava vendo": ia para o player e recomeçava do zero, com outro
                    // parado no meio logo atrás. Vale a regra da linha Continuar das telas (24/12/2026).
                    val i = recentes(d, Int.MAX_VALUE).firstOrNull { it !is Item.DeFilme || Vod.deveRetomar(d.posicoes[it.filme.chave]) }
                    if (i == null) recusadas += "$tipo: nada começado em Filmes e Séries"
                    else continuarItem(i, d)?.let { acoes += ComandosIa.Acao.Continuar(it) } ?: run { recusadas += "$tipo: a série não abriu (sem internet?)" }
                }
                is ComandosIa.Acao.TirarDoContinuar -> {
                    val n = noContinuar(a.pedido, d)
                    if (n == null) recusadas += "$tipo: \"${a.pedido.take(40)}\" não está no Continuar"
                    else acoes += ComandosIa.Acao.TirarDoContinuar(a.pedido, n)
                }
                is ComandosIa.Acao.ProximoEpisodio -> {
                    val s = if (a.pedido.isEmpty()) recentes(d, Int.MAX_VALUE).filterIsInstance<Item.DeSerie>().firstOrNull()?.serie
                        else (achar(a.pedido, d, soSeries = true) as? Item.DeSerie)?.serie
                    if (s == null) { recusadas += if (a.pedido.isEmpty()) "$tipo: nenhuma série vista ainda" else "$tipo: não achei a série \"${a.pedido.take(40)}\""; continue }
                    val f = d.ficha(s) ?: run { recusadas += "$tipo: a série não abriu (sem internet?)"; null } ?: continue
                    val ep = proximo(f, d.ultimos[s.chave])
                    if (ep == null) recusadas += "$tipo: não há episódio depois do último visto"
                    else acoes += ComandosIa.Acao.ProximoEpisodio(a.pedido, alvoEpisodio(s, ep, doComeco = true))
                }
                else -> {}
            }
        }
        return ComandosIa.Plano(acoes, plano.resposta, recusadas)
    }

    /**
     * O título do Continuar que combina com [termo] (a mesma regra do [achar]), procurado SÓ entre os que estão lá: filmes
     * com ponto para retomar ([Vod.deveRetomar], a regra da tela Filmes) e séries com episódio aberto (tela Séries).
     */
    fun noContinuar(termo: String, d: Dados): NoContinuar? {
        val so = Dados(d.filmes.filter { Vod.deveRetomar(d.posicoes[it.chave]) }, d.series.filter { it.chave in d.ultimos },
            d.posicoes, d.ultimos, d.ficha)
        return when (val i = achar(termo, so)) {
            is Item.DeFilme -> NoContinuar(i.filme.chave, serie = false, Vod.nomeLimpo(i.filme.nome))
            is Item.DeSerie -> NoContinuar(i.serie.chave, serie = true, Vod.nomeLimpo(i.serie.nome))
            null -> null
        }
    }

    /** O episódio depois do último aberto; sem nenhum aberto, o primeiro. */
    fun proximo(f: FichaSerie, ultimo: UltimoEpisodio?): Episodio? {
        val todos = Series.emOrdem(f)
        if (ultimo == null) return todos.firstOrNull()
        val atual = todos.firstOrNull { it.id == ultimo.episodioId } ?: todos.firstOrNull { it.temporada == ultimo.temporada && it.numero == ultimo.numero } ?: return null
        return Series.proximo(f, atual)
    }

    /** Filme: de onde parou (o player decide). Série: o que o botão principal da ficha ofereceria ([Series.sugestao]). */
    private fun continuarItem(i: Item, d: Dados): Alvo? = when (i) {
        is Item.DeFilme -> alvoFilme(i.filme)
        is Item.DeSerie -> d.ficha(i.serie)?.let { f -> Series.sugestao(f, i.serie.fonteId, d.ultimos[i.serie.chave], d.posicoes) }
            ?.let { (ep, _) -> alvoEpisodio(i.serie, ep, doComeco = false) }
    }

    private fun ehVod(a: ComandosIa.Acao) = a is ComandosIa.Acao.TocarTitulo || a is ComandosIa.Acao.Continuar ||
        a is ComandosIa.Acao.ProximoEpisodio || a is ComandosIa.Acao.OQueEstavaVendo || a is ComandosIa.Acao.TirarDoContinuar
}
