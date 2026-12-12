package br.paulo.tvlauncher.player

import br.paulo.tvlauncher.player.SincronizarFilmes.EntradaSimkl
import br.paulo.tvlauncher.player.SincronizarFilmes.Item
import br.paulo.tvlauncher.player.SincronizarFilmes.PlanoSimkl
import br.paulo.tvlauncher.player.SincronizarFilmes.Tipo
import br.paulo.tvlauncher.player.SincronizarFilmes.data
import br.paulo.tvlauncher.player.SincronizarFilmes.idsJson
import br.paulo.tvlauncher.player.SincronizarFilmes.lerData
import br.paulo.tvlauncher.player.SincronizarFilmes.lerIds
import br.paulo.tvlauncher.player.SincronizarFilmes.lerItem
import br.paulo.tvlauncher.player.SincronizarFilmes.mudou
import br.paulo.tvlauncher.player.SincronizarFilmes.simklChave
import org.json.JSONArray
import org.json.JSONObject

/**
 * A biblioteca do Simkl na sincronização de filmes e séries: ler /sync/all-items e /sync/activities, a cópia local e
 * o plano de chamadas pelo guia /sync. Saiu de [SincronizarFilmes] na fase 5 da refatoração G (mesmos nomes lá, com o
 * prefixo simkl), sem mudar comportamento. Só lógica pura, testada na JVM.
 */
object SyncSimkl {
    /** As três listas de /sync/all-items, com o campo do título e o tipo de cada uma (anime conta como série). */
    private fun SimklLibrary.grupos() = listOf(Triple(movies, false, Tipo.FILME), Triple(shows, true, Tipo.SERIE), Triple(anime, true, Tipo.SERIE))

    /**
     * GET /sync/all-items: {"movies":[{"movie":{...},"status":"plantowatch","last_watched_at":...}],
     * "shows":[{"show":{...},"status":"watching"}], "anime":[{"show":{...},...}]}. Anime conta como série.
     */
    fun lerTodos(json: String): List<EntradaSimkl>? {
        // Ilegível ou cortado: null (a sincronização pula; lista vazia apagaria tudo).
        val o = TmdbJson.top(json, SimklLibrary.serializer()) ?: return null
        val r = ArrayList<EntradaSimkl>()
        for ((a, serie, tipo) in o.grupos()) for (e in a ?: continue) {
            if (e == null) continue
            val item = lerItem(if (serie) e.show else e.movie, tipo) ?: continue
            r += EntradaSimkl(item, e.status.orEmpty(), lerData(e.lastWatchedAt) ?: lerData(e.addedToWatchlistAt) ?: 0)
        }
        return r
    }

    /** GET /sync/activities: o "all" (se não mudou, nada mudou: a doc manda parar aí). */
    fun lerAtividades(json: String): Map<String, String> {
        val o = TmdbJson.top(json, SyncActivities.serializer()) ?: return emptyMap()
        val m = HashMap<String, String>()
        data(o.all)?.let { m["all"] = it }
        for ((g, x) in listOf("movies" to o.movies, "tv_shows" to o.tvShows, "anime" to o.anime)) {
            if (x == null) continue
            for ((c, v) in listOf("plantowatch" to x.plantowatch, "completed" to x.completed, "watching" to x.watching,
                    "playback" to x.playback, "removed_from_list" to x.removedFromList)) data(v)?.let { m["$g.$c"] = it }
        }
        return m
    }

    /**
     * GET /sync/all-items?extended=simkl_ids_only: só o ids.simkl de cada item da biblioteca (até 60 mil). Serve para
     * achar o que a pessoa tirou lá fora (o date_from só traz o que entrou ou mudou). null = resposta ilegível.
     */
    fun lerIds(json: String): Set<Int>? {
        val o = TmdbJson.top(json, SimklLibrary.serializer()) ?: return null
        val r = HashSet<Int>()
        for ((a, serie, _) in o.grupos()) for (e in a ?: continue) {
            if (e == null) continue
            // Os ids no título ({movie|show:{ids}}) ou soltos no item.
            val m = if (serie) e.show else e.movie
            val ids = m?.ids ?: e.ids ?: continue
            (ids.simkl ?: ids.simklId)?.let { r += it }
        }
        return r
    }

    /** Junta o que veio do Simkl (fase 1 ou date_from) à cópia local: o novo substitui o velho do mesmo título. */
    fun mesclar(cache: Map<String, EntradaSimkl>, novos: List<EntradaSimkl>): Map<String, EntradaSimkl> {
        val r = LinkedHashMap(cache)
        for (e in novos) {
            val k = simklChave(e.item) ?: continue
            // O provisório ("t…") do mesmo título sai: agora temos o id do Simkl.
            e.item.ids.tmdb?.let { r.remove("t$it:${e.item.tipo.name}") }
            r[k] = e
        }
        return r
    }

    /** Tira da cópia local o que não está mais na lista de ids de lá. Provisórios ("t…") ficam: não dá para julgar. */
    fun tirarSumidos(cache: Map<String, EntradaSimkl>, idsLa: Set<Int>): Map<String, EntradaSimkl> =
        cache.filter { (k, _) -> !k.startsWith("s") || k.drop(1).toIntOrNull()?.let { it in idsLa } == true }

    /**
     * O que nós mesmos mandamos (pôr na lista, tirar, marcar visto), já na cópia local, para não pedir de volta.
     * [status] null = tirou da lista. Acha o título pelo id TMDB e tipo.
     */
    fun marcar(cache: Map<String, EntradaSimkl>, item: Item, status: String?, quandoMs: Long): Map<String, EntradaSimkl> {
        val tmdb = item.ids.tmdb ?: return cache
        val r = LinkedHashMap(cache)
        val achados = r.filterValues { it.item.tipo == item.tipo && it.item.ids.tmdb == tmdb }.keys
        if (status == null) { achados.forEach { r.remove(it) }; return r }
        if (achados.isEmpty()) simklChave(item)?.let { r[it] = EntradaSimkl(item, status, quandoMs) }
        else achados.forEach { k -> r[k] = r.getValue(k).copy(status = status, quandoMs = quandoMs) }
        return r
    }

    fun bibliotecaParaJson(cache: Map<String, EntradaSimkl>): JSONArray = JSONArray().apply {
        for (e in cache.values) put(JSONObject().put("t", if (e.item.tipo == Tipo.FILME) "F" else "S")
            .put("ids", idsJson(e.item.ids)).put("n", e.item.titulo).put("a", e.item.ano ?: 0).put("s", e.status).put("q", e.quandoMs))
    }

    /**
     * Ids do Simkl que a biblioteca da pessoa já traz, por id TMDB (chave de [InfoExterna.chaveTmdb]). A nota noturna
     * usa isso em vez de perguntar ao /redirect, que é uma busca ao vivo sem cache (Simkl, Ennergizer, 18/11/2026).
     */
    fun idsPorTmdb(biblioteca: Collection<EntradaSimkl>): Map<String, Int> {
        val r = HashMap<String, Int>()
        for (e in biblioteca) {
            val tmdb = e.item.ids.tmdb ?: continue; val simkl = e.item.ids.simkl ?: continue
            r.putIfAbsent(InfoExterna.chaveTmdb(tmdb, e.item.tipo == Tipo.SERIE), simkl)
        }
        return r
    }

    fun bibliotecaDeJson(a: JSONArray?): Map<String, EntradaSimkl> {
        val r = LinkedHashMap<String, EntradaSimkl>()
        if (a == null) return r
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            val tipo = if (o.optString("t") == "F") Tipo.FILME else Tipo.SERIE
            val ids = lerIds(o.optJSONObject("ids")).takeIf { !it.vazio } ?: continue
            val titulo = if (o.isNull("n")) "" else o.optString("n")
            val status = if (o.isNull("s")) "" else o.optString("s")
            val item = Item(tipo, ids, titulo, o.optInt("a", 0).takeIf { it > 0 })
            simklChave(item)?.let { r[it] = EntradaSimkl(item, status, o.optLong("q", 0)) }
        }
        return r
    }

    fun plano(antes: Map<String, String>?, agora: Map<String, String>, temCopia: Boolean, querPausas: Boolean, temPausas: Boolean): PlanoSimkl {
        val pausas = querPausas && (!temPausas || mudou(antes, agora, "movies.playback", "tv_shows.playback", "anime.playback"))
        val desde = antes?.get("all")
        if (!temCopia || desde == null || agora["all"] == null) return PlanoSimkl(true, null, false, pausas)
        if (desde == agora["all"]) return PlanoSimkl(false, null, false, pausas)
        return PlanoSimkl(false, desde, mudou(antes, agora, "movies.removed_from_list", "tv_shows.removed_from_list", "anime.removed_from_list"), pausas)
    }

    /**
     * A foto salva depois que NÓS tiramos algo da lista: só os removed_from_list andam (para não baixar a lista de ids
     * por causa da nossa própria remoção). O "all" fica o antigo: o próximo date_from traz o que mandamos, já com o id
     * do Simkl.
     */
    fun fotoAposTirar(salva: Map<String, String>, nova: Map<String, String>): Map<String, String> =
        salva + nova.filterKeys { it.endsWith(".removed_from_list") }
}
