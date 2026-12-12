package br.paulo.tvlauncher.player

import br.paulo.tvlauncher.ShortText
import java.time.Instant
import org.json.JSONArray
import org.json.JSONObject

/**
 * Fatia 3 dos serviços de filmes (14/11/2026): Trakt e Simkl sincronizados com Interesses, Assistidos e Continuar, o
 * "contar o que eu assisto" (scrobble) e as listas de fora como categorias em LISTAS. Só a lógica pura (testada na JVM):
 * ler as respostas, montar os corpos, as regras de conflito e o cruzamento lista x catálogo. A rede e o disco ficam em
 * ServicosSync.
 *
 * Formatos lidos das documentações: Trakt (trakt.docs.apiary.io: sync/last_activities, sync/watchlist, sync/watched,
 * sync/playback, scrobble, users/lists, users/likes), Simkl (api.simkl.org: sync/activities, sync/all-items,
 * sync/add-to-list, sync/history, scrobble) e MDBList (api.mdblist.com/schema: lists/user, lists/liked, lists/top,
 * lists/{id}/items). Listas do Simkl ficam de fora: na API elas exigem conta PRO/VIP.
 *
 * Regras (brief da fatia 3):
 *  - nada vai para fora sem o dono ligar; Modo visita e perfil infantil nunca mandam nada ([podeEnviar]);
 *  - visto é união: nunca desmarca sozinho ([vistosParaTrazer], [vistosParaEnviar]);
 *  - Interesses é uma mescla de três vias com a foto da última sincronização ([mesclarInteresses]): o que alguém tirou
 *    não volta;
 *  - "visto" só vai quando a NOSSA régua de concluído marcar ([decidirFim]); fora disso, pausa (o Trakt e o Simkl
 *    marcam visto no stop acima de 80%).
 */
object SincronizarFilmes {
    enum class Tipo { FILME, SERIE }

    data class Ids(val tmdb: Int? = null, val imdb: String? = null, val trakt: Int? = null, val simkl: Int? = null) {
        val vazio: Boolean get() = tmdb == null && imdb == null && trakt == null && simkl == null
    }

    data class Item(val tipo: Tipo, val ids: Ids, val titulo: String = "", val ano: Int? = null)

    data class Ep(val temporada: Int, val numero: Int)

    /** Um progresso parado em outro aparelho (0 a 100). [ep] só nas séries. [id] = o da pausa no serviço. */
    data class Pausa(val item: Item, val ep: Ep?, val progresso: Float, val quandoMs: Long, val id: Long = 0)

    /** Um título visto lá fora. Nas séries, [eps] = os episódios vistos. */
    data class Visto(val item: Item, val quandoMs: Long, val eps: Set<Ep> = emptySet())

    /** Uma lista de fora (Trakt ou MDBList) que pode virar categoria. [dono] = slug do dono no Trakt (lista curtida). */
    data class ListaFora(val servico: String, val id: String, val nome: String, val total: Int, val dono: String = "") {
        /** Chave estável da categoria na coluna e no disco. */
        val chave: String get() = "$servico:$id"
    }

    // ================================================================ leitura comum

    private fun inteiro(o: JSONObject, k: String): Int? = when (val v = o.opt(k)) {
        is Number -> v.toInt().takeIf { it > 0 }
        is String -> v.trim().toIntOrNull()?.takeIf { it > 0 }
        else -> null
    }

    /** Os ids de um item salvo na nossa cópia da biblioteca ([simklBibliotecaParaJson]); as respostas de fora usam [ids]. */
    fun lerIds(o: JSONObject?): Ids {
        if (o == null) return Ids()
        val imdb = o.optString("imdb").trim().takeIf { InfoExterna.idImdbValido(it) }
        return Ids(inteiro(o, "tmdb"), imdb, inteiro(o, "trakt"), inteiro(o, "simkl") ?: inteiro(o, "simkl_id"))
    }

    /** Os ids de uma resposta do Trakt, Simkl ou MDBList ([SyncModels]). */
    private fun ids(o: SyncIds?): Ids {
        if (o == null) return Ids()
        val imdb = o.imdb.orEmpty().trim().takeIf { InfoExterna.idImdbValido(it) }
        return Ids(o.tmdb, imdb, o.trakt, o.simkl ?: o.simklId)
    }

    internal fun lerItem(o: SyncMedia?, tipo: Tipo): Item? {
        if (o == null) return null
        val ids = ids(o.ids)
        if (ids.vazio) return null
        return Item(tipo, ids, o.title?.takeIf { it != "null" }.orEmpty(), o.year)
    }

    /** Data ISO do Trakt/Simkl ("2014-11-20T07:01:32.000Z") em ms; null se não vier. */
    fun lerData(s: String?): Long? = s?.takeIf { it.isNotBlank() && it != "null" }?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }

    /** Uma data de atividade guardada como veio; vazia, "null" ou ausente = fora. */
    internal fun data(s: String?): String? = s?.takeIf { it.isNotBlank() && it != "null" }

    // ================================================================ Trakt

    /**
     * Itens de uma lista do Trakt: watchlist (GET /sync/watchlist/{movies|shows}) ou lista (GET .../items/{movie,show}).
     * Cada um é {type:"movie", movie:{...}} ou {type:"show", show:{...}}; temporada, episódio e pessoa ficam de fora.
     */
    fun traktLerItens(json: String): List<Item>? {
        // Corpo ilegível (ou cortado no limite de 2 MB) = null, nunca "lista vazia": vazia apagaria os Interesses daqui.
        val a = SyncJson.lista(json, SyncEntry.serializer()) ?: return null
        return a.mapNotNull { o ->
            if (o == null) return@mapNotNull null
            when (o.type?.trim()) {
                "movie" -> lerItem(o.movie, Tipo.FILME)
                "show" -> lerItem(o.show, Tipo.SERIE)
                null, "" -> o.movie?.let { lerItem(it, Tipo.FILME) } ?: o.show?.let { lerItem(it, Tipo.SERIE) }
                else -> null
            }
        }
    }

    /** GET /sync/watched/{movies|shows}: [{plays, last_watched_at, movie|show, seasons:[{number, episodes:[{number}]}]}]. */
    fun traktLerVistos(json: String, tipo: Tipo): List<Visto>? {
        val a = SyncJson.lista(json, SyncEntry.serializer()) ?: return null
        return a.mapNotNull { o ->
            if (o == null) return@mapNotNull null
            val item = lerItem(if (tipo == Tipo.FILME) o.movie else o.show, tipo) ?: return@mapNotNull null
            val reset = lerData(o.resetAt)
            val eps = HashSet<Ep>()
            for (t in o.seasons.orEmpty()) {
                if (t == null) continue
                val n = (t.number ?: -1).takeIf { it >= 0 } ?: continue
                for (e in t.episodes ?: continue) {
                    if (e == null) continue
                    // Reassistindo (reset_at): o que foi visto antes do recomeço não conta.
                    if (reset != null && (lerData(e.lastWatchedAt) ?: Long.MAX_VALUE) < reset) continue
                    (e.number ?: -1).takeIf { it >= 0 }?.let { eps += Ep(n, it) }
                }
            }
            Visto(item, lerData(o.lastWatchedAt) ?: 0, eps)
        }
    }

    /** GET /sync/playback: [{progress, paused_at, id, type:"movie"|"episode", movie | episode+show}]. */
    fun traktLerPausas(json: String): List<Pausa> =
        SyncJson.lista(json, SyncEntry.serializer())?.mapNotNull { lerPausa(it) }.orEmpty()

    /** Uma pausa no formato do Trakt (o Simkl usa o mesmo desenho em /sync/playback). */
    private fun lerPausa(o: SyncEntry?): Pausa? {
        if (o == null) return null
        val prog = (o.progress ?: -1.0).toFloat().takeIf { it in 0f..100f } ?: return null
        val quando = lerData(o.pausedAt) ?: 0
        val id = o.id ?: 0
        val ep = o.episode
        return if (ep != null || o.type == "episode") {
            val s = lerItem(o.show, Tipo.SERIE) ?: return null
            val t = ep?.season ?: -1; val n = ep?.number ?: -1
            if (t < 0 || n < 0) return null
            Pausa(s, Ep(t, n), prog, quando, id)
        } else {
            Pausa(lerItem(o.movie, Tipo.FILME) ?: return null, null, prog, quando, id)
        }
    }

    /**
     * GET /sync/last_activities: as datas que dizem o que mudou. Guardamos só as que pedem uma leitura: comparar com as
     * da última vez e buscar só o que mudou ([mudou]).
     */
    fun traktLerAtividades(json: String): Map<String, String> {
        val o = TmdbJson.top(json, SyncActivities.serializer()) ?: return emptyMap()
        val m = HashMap<String, String>()
        fun pega(chave: String, v: String?) { data(v)?.let { m[chave] = it } }
        pega("movies.watched_at", o.movies?.watchedAt); pega("movies.paused_at", o.movies?.pausedAt)
        pega("episodes.watched_at", o.episodes?.watchedAt); pega("episodes.paused_at", o.episodes?.pausedAt)
        pega("watchlist.updated_at", o.watchlist?.updatedAt); pega("movies.watchlisted_at", o.movies?.watchlistedAt)
        pega("shows.watchlisted_at", o.shows?.watchlistedAt); pega("lists.updated_at", o.lists?.updatedAt)
        pega("all", o.all)
        return m
    }

    /** Alguma das [campos] mudou desde [antes]? (Sem a foto de antes, tudo mudou.) */
    fun mudou(antes: Map<String, String>?, agora: Map<String, String>, vararg campos: String): Boolean =
        antes == null || campos.any { antes[it] != agora[it] }

    /**
     * A foto nova sem avançar os [campos] de uma parte que falhou (5xx, sem rede, resposta ilegível): eles ficam como
     * estavam (ou somem, sem foto antiga), e a próxima sincronização busca essa parte de novo. Antes a foto andava
     * inteira mesmo com a busca falhando, e o visto/pausa daquela vez só chegava quando outra coisa mudasse lá fora.
     */
    fun fotoSemAvancar(antes: Map<String, String>?, agora: Map<String, String>, vararg campos: String): Map<String, String> {
        val r = agora.toMutableMap()
        for (c in campos) { val v = antes?.get(c); if (v == null) r.remove(c) else r[c] = v }
        return r
    }

    /** GET /users/me/lists: [{name, item_count, ids:{trakt, slug}}]. */
    fun traktLerListas(json: String): List<ListaFora> =
        SyncJson.lista(json, TraktListInfo.serializer())?.mapNotNull { lerListaTrakt(it, "") }.orEmpty()

    /** GET /users/me/likes/lists: [{liked_at, type:"list", list:{..., user:{ids:{slug}}}}]. */
    fun traktLerCurtidas(json: String): List<ListaFora> =
        SyncJson.lista(json, TraktLike.serializer())?.mapNotNull { c ->
            val l = c?.list ?: return@mapNotNull null
            lerListaTrakt(l, l.user?.ids?.slug.orEmpty())
        }.orEmpty()

    private fun lerListaTrakt(o: TraktListInfo?, dono: String): ListaFora? {
        if (o == null) return null
        val id = o.ids?.trakt ?: return null
        val nome = o.name?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return ListaFora("trakt", id.toString(), ShortText.name(nome, 80), o.itemCount ?: 0, dono)
    }

    // ================================================================ Simkl

    /** Um item de /sync/all-items com o status em que está na lista do Simkl. */
    data class EntradaSimkl(val item: Item, val status: String, val quandoMs: Long)

    /**
     * Quais chamadas fazer, pelo guia /sync do Simkl (api.simkl.org/guides/sync). [antes] = a foto de /sync/activities
     * salva da última vez; [agora] = a de agora.
     *  - sem cópia local (ou sem foto): fase 1, a biblioteca inteira, uma vez;
     *  - "all" igual: nada mudou lá, para aqui;
     *  - "all" mudou: só o que mudou desde a foto (date_from = o "all" salvo), e a lista de ids se algum
     *    removed_from_list andou (tirar não aparece no date_from).
     * As pausas (/sync/playback) só quando a pessoa usa "continuar" e o playback andou (ou nunca vieram).
     */
    data class PlanoSimkl(val completo: Boolean, val desde: String?, val conferirTirados: Boolean, val pausas: Boolean)

    /**
     * Chave de um item na cópia local da biblioteca do Simkl: "s<id simkl>"; um item que nós mesmos mandamos e ainda
     * não voltou de lá (sem id simkl) fica como "t<tmdb>:<tipo>" até o próximo date_from trazer o id de verdade.
     */
    fun simklChave(i: Item): String? = i.ids.simkl?.let { "s$it" } ?: i.ids.tmdb?.let { "t$it:${i.tipo.name}" }

    // As funções do Simkl ficam em SyncSimkl.kt (fase 5 da refatoração G); estes nomes continuam valendo.
    fun simklLerTodos(json: String) = SyncSimkl.lerTodos(json)
    fun simklLerAtividades(json: String) = SyncSimkl.lerAtividades(json)
    fun simklLerIds(json: String) = SyncSimkl.lerIds(json)
    fun simklMesclar(cache: Map<String, EntradaSimkl>, novos: List<EntradaSimkl>) = SyncSimkl.mesclar(cache, novos)
    fun simklTirarSumidos(cache: Map<String, EntradaSimkl>, idsLa: Set<Int>) = SyncSimkl.tirarSumidos(cache, idsLa)
    fun simklMarcar(cache: Map<String, EntradaSimkl>, item: Item, status: String?, quandoMs: Long) = SyncSimkl.marcar(cache, item, status, quandoMs)
    fun simklBibliotecaParaJson(cache: Map<String, EntradaSimkl>) = SyncSimkl.bibliotecaParaJson(cache)
    fun simklIdsPorTmdb(biblioteca: Collection<EntradaSimkl>) = SyncSimkl.idsPorTmdb(biblioteca)
    fun simklBibliotecaDeJson(a: JSONArray?) = SyncSimkl.bibliotecaDeJson(a)
    fun simklPlano(antes: Map<String, String>?, agora: Map<String, String>, temCopia: Boolean, querPausas: Boolean, temPausas: Boolean) =
        SyncSimkl.plano(antes, agora, temCopia, querPausas, temPausas)
    fun simklFotoAposTirar(salva: Map<String, String>, nova: Map<String, String>) = SyncSimkl.fotoAposTirar(salva, nova)

    /** GET /sync/playback: a doc do Simkl usa o mesmo desenho do Trakt (progress, paused_at, movie | show + episode). */
    fun simklLerPausas(json: String): List<Pausa> = traktLerPausas(json)

    // ================================================================ MDBList

    /** GET /lists/user ([{id, name, slug, items}]), /lists/top e /lists/search (o mesmo desenho) e /lists/liked ({lists:[...]}). */
    fun mdblistLerListas(json: String): List<ListaFora> {
        val a = SyncJson.lista(json, MdblistListInfo.serializer()) ?: TmdbJson.top(json, MdblistLiked.serializer())?.lists
            ?: return emptyList()
        return a.mapNotNull { o ->
            if (o == null) return@mapNotNull null
            val id = o.id ?: return@mapNotNull null
            val nome = o.name?.trim()?.takeIf { it.isNotEmpty() && it != "null" } ?: return@mapNotNull null
            ListaFora("mdblist", id.toString(), ShortText.name(nome, 80), o.items ?: 0, o.userName?.takeIf { it != "null" }.orEmpty())
        }
    }

    /** GET /lists/{id}/items: {"movies":[{rank, title, release_year, ids:{imdb, tmdb}}], "shows":[...]} na ordem do rank. */
    fun mdblistLerItens(json: String): List<Item> {
        val o = TmdbJson.top(json, MdblistItems.serializer()) ?: return emptyList()
        val r = ArrayList<Pair<Int, Item>>()
        for ((a, tipo) in listOf(o.movies to Tipo.FILME, o.shows to Tipo.SERIE)) for (e in a ?: continue) {
            if (e == null) continue
            val ids = ids(e.ids).let { if (it.imdb == null) it.copy(imdb = e.imdbId?.trim()?.takeIf { s -> InfoExterna.idImdbValido(s) }) else it }
            if (ids.vazio) continue
            r += (e.rank ?: Int.MAX_VALUE) to Item(tipo, ids, e.title?.takeIf { it != "null" }.orEmpty(), e.releaseYear)
        }
        return r.sortedBy { it.first }.map { it.second }
    }

    // ================================================================ corpos (o que vai para fora)

    internal fun idsJson(ids: Ids): JSONObject = JSONObject().apply {
        ids.trakt?.let { put("trakt", it) }; ids.simkl?.let { put("simkl", it) }
        ids.tmdb?.let { put("tmdb", it) }; ids.imdb?.let { put("imdb", it) }
    }

    private fun objeto(i: Item): JSONObject = JSONObject().put("ids", idsJson(i.ids)).apply {
        if (i.titulo.isNotEmpty()) put("title", i.titulo); i.ano?.let { put("year", it) }
    }

    /**
     * {"movies":[{ids}], "shows":[{ids}]} para a watchlist do Trakt (POST /sync/watchlist e /remove). Com [simklPara],
     * cada item leva "to" (POST /sync/add-to-list do Simkl: "plantowatch").
     */
    fun corpoItens(itens: List<Item>, simklPara: String? = null): String {
        val o = JSONObject()
        val filmes = JSONArray(); val series = JSONArray()
        for (i in itens) {
            val x = objeto(i).apply { if (simklPara != null) put("to", simklPara) }
            if (i.tipo == Tipo.FILME) filmes.put(x) else series.put(x)
        }
        if (filmes.length() > 0) o.put("movies", filmes)
        if (series.length() > 0) o.put("shows", series)
        return o.toString()
    }

    /** POST /sync/history (Trakt e Simkl): filmes vistos com a data, e episódios de séries agrupados por temporada. */
    fun corpoHistorico(filmes: List<Pair<Item, Long>>, episodios: List<Triple<Item, Ep, Long>> = emptyList()): String {
        val o = JSONObject()
        if (filmes.isNotEmpty()) o.put("movies", JSONArray().apply {
            for ((i, q) in filmes) put(objeto(i).put("watched_at", Instant.ofEpochMilli(q).toString()))
        })
        if (episodios.isNotEmpty()) o.put("shows", JSONArray().apply {
            for ((_, eps) in episodios.groupBy { it.first.ids }) {
                val primeiro = eps.first().first
                put(objeto(primeiro).put("seasons", JSONArray().apply {
                    for ((t, daTemp) in eps.groupBy { it.second.temporada }.toSortedMap()) put(JSONObject().put("number", t).put("episodes", JSONArray().apply {
                        for ((_, e, q) in daTemp.sortedBy { it.second.numero }) put(JSONObject().put("number", e.numero).put("watched_at", Instant.ofEpochMilli(q).toString()))
                    }))
                }))
            }
        })
        return o.toString()
    }

    /** POST /scrobble/{start|pause|stop}: {"movie":{...},"progress":12.5} ou {"show":{...},"episode":{season,number},"progress":..}. */
    fun corpoScrobble(item: Item, ep: Ep?, progresso: Float): String {
        val o = JSONObject().put("progress", Math.round(progresso.coerceIn(0f, 100f) * 100) / 100.0)
        if (item.tipo == Tipo.FILME || ep == null) o.put("movie", objeto(item))
        else o.put("show", objeto(item)).put("episode", JSONObject().put("season", ep.temporada).put("number", ep.numero))
        return o.toString()
    }

    // ================================================================ regras

    /** O que fazer quando o vídeo para. */
    enum class AcaoFim { PAUSAR, PARAR, HISTORICO, NADA }

    /**
     * Marca do dono apagado: a sincronização não é de ninguém e fica parada até alguém ligar de novo. Nunca é a chave
     * de um perfil de verdade (nem a "" de sem conta), então [donoCerto] dá false para todos.
     */
    const val SEM_DONO = "#sem-dono"

    /** Resultado da mescla dos Interesses: o novo conjunto local e o que mandar para fora. */
    data class Mescla(val local: Set<Int>, val adicionarFora: Set<Int>, val tirarFora: Set<Int>, val base: Set<Int>)

    const val INTERVALO_MS = 20 * 60_000L

    // ================================================================ cruzamento lista x catálogo

    /** Um título do catálogo, para cruzar com uma lista de fora. */
    data class Titulo(val chave: String, val tmdb: Int?, val nomeAno: String)

    // As regras (decidirFim, dono, mescla dos Interesses, vistos, pausas, cruzar...): SyncRules.kt (Refatoração G, fase 5).

    // ================================================================ opções (o que o dono ligou)

    /** Por conta (Trakt ou Simkl). Tudo começa desligado. */
    data class Opcoes(val interesses: Boolean = false, val assistidos: Boolean = false, val continuar: Boolean = false, val contar: Boolean = false)

    fun opcoesParaJson(o: Opcoes): JSONObject = JSONObject().put("interesses", o.interesses).put("assistidos", o.assistidos)
        .put("continuar", o.continuar).put("contar", o.contar)

    fun opcoesDeJson(o: JSONObject?): Opcoes = if (o == null) Opcoes() else
        Opcoes(o.optBoolean("interesses"), o.optBoolean("assistidos"), o.optBoolean("continuar"), o.optBoolean("contar"))

    fun listasParaJson(l: List<ListaFora>): JSONArray = JSONArray().apply {
        for (x in l) put(JSONObject().put("s", x.servico).put("id", x.id).put("n", x.nome).put("t", x.total).put("d", x.dono))
    }

    /** Só as listas de um serviço em [connected] (ids, ex.: "trakt"): a de quem saiu da conta não vira categoria. Pura. */
    fun listsWithAccount(l: List<ListaFora>, connected: Set<String>): List<ListaFora> = l.filter { it.servico in connected }

    internal fun JSONObject.textoJson(k: String): String = if (isNull(k)) "" else optString(k)

    fun listasDeJson(a: JSONArray?): List<ListaFora> {
        if (a == null) return emptyList()
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val s = o.textoJson("s").takeIf { it == "trakt" || it == "mdblist" } ?: return@mapNotNull null
            val id = o.textoJson("id").takeIf { it.matches(Regex("[0-9]{1,12}")) } ?: return@mapNotNull null
            ListaFora(s, id, o.textoJson("n").take(80), o.optInt("t"), o.textoJson("d").take(60))
        }.distinctBy { it.chave }.take(MAX_LISTAS)
    }

    /** Listas escolhidas no máximo (cada uma é uma categoria fixa na coluna). */
    const val MAX_LISTAS = 8

    fun itensParaJson(l: List<Item>): JSONArray = JSONArray().apply {
        for (i in l) put(JSONObject().put("f", i.tipo == Tipo.FILME).put("ids", idsJson(i.ids)).put("n", i.titulo).apply { i.ano?.let { put("a", it) } })
    }

    fun itensDeJson(a: JSONArray?): List<Item> {
        if (a == null) return emptyList()
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val ids = lerIds(o.optJSONObject("ids")).takeUnless { it.vazio } ?: return@mapNotNull null
            Item(if (o.optBoolean("f")) Tipo.FILME else Tipo.SERIE, ids, o.textoJson("n"), o.optInt("a", 0).takeIf { it > 0 })
        }
    }
}
