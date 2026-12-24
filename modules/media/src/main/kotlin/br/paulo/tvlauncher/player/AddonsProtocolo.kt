package br.paulo.tvlauncher.player

import br.paulo.tvlauncher.BuildConfig
import br.paulo.tvlauncher.PlayPolicy
import br.paulo.tvlauncher.optText
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.json.JSONArray
import org.json.JSONObject

/**
 * Addons no protocolo do Stremio (16/11/2026, decisão do Paulo: "compatível com Stremio, só HTTP"). Lógica pura, sem
 * Android (AddonsProtocoloTest). Protocolo: https://github.com/Stremio/stremio-addon-sdk/blob/master/docs/protocol.md
 *
 * Um addon é um endereço HTTP com `/manifest.json` e rotas `/{recurso}/{tipo}/{id}[/{extras}].json`. Recursos que lemos:
 * `catalog` (listas), `meta` (ficha), `stream` (de onde tocar) e `subtitles`. Os eventos `player`/`library` (rastreadores)
 * NÃO são mandados: ninguém recebe o que se assiste aqui por um addon.
 *
 * Regras da Sofaly, nesta ordem (ver docs/addons.md):
 *  1. Só vídeo por HTTP(S). Fonte de torrent (`infoHash`, magnet), Usenet, arquivo compactado, YouTube e link externo são
 *     ignorados: a Sofaly não tem P2P (veto do Paulo, 11/11/2026) e não abre outros apps a partir de um addon.
 *  2. Addon que se declara P2P (`behaviorHints.p2p`) ou adulto (`behaviorHints.adult`) é recusado na instalação.
 *  3. O app não traz loja nem lista de addons: só se instala colando o endereço (painel ou QR), com o PIN.
 *  4. Ids `tt…` (IMDb) são só ids: a ficha deles vem do próprio addon ou do TMDB (/find), nunca do Cinemeta/IMDb.
 */
object AddonsProtocolo {
    const val MAX_ADDONS = 20
    const val MAX_ITENS_CATALOGO = 200
    const val MAX_FONTES = 60

    /** Os recursos que a Sofaly usa. Na Play `stream` entra (PlayPolicy.Power.ADDON_STREAMS), menos na versão reserva. */
    fun recursosUteis(play: Boolean): List<String> =
        listOf("catalog", "meta", "stream", "subtitles").filter { it != "stream" || PlayPolicy.allowed(PlayPolicy.Power.ADDON_STREAMS, play) }

    data class CatalogoDecl(val tipo: String, val id: String, val nome: String, val extras: List<String>, val obrigatorios: List<String>,
                            val generos: List<String>) {
        val temBusca get() = "search" in extras
        /**
         * Catálogo que só funciona com um extra obrigatório que não sabemos preencher (ex.: só busca) não vira linha.
         * Gênero obrigatório COM opções vira linha com a primeira opção, como o Stremio faz (ex.: Live Channels, um
         * catálogo por país com gênero "All" obrigatório).
         */
        val listavel get() = obrigatorios.none { it != "skip" && !(it == "genre" && generos.isNotEmpty()) }

        /** Gênero a mandar quando a tela não escolheu nenhum: a primeira opção, só se o gênero for obrigatório. */
        fun generoPadrao(): String? = generos.firstOrNull()?.takeIf { "genre" in obrigatorios }
    }

    data class Recurso(val nome: String, val tipos: List<String>?, val prefixos: List<String>?)

    data class Manifesto(
        val id: String, val versao: String, val nome: String, val descricao: String, val logo: String,
        val tipos: List<String>, val prefixos: List<String>?, val recursos: List<Recurso>, val catalogos: List<CatalogoDecl>,
        val p2p: Boolean, val adulto: Boolean, val configuracaoObrigatoria: Boolean,
    ) {
        fun tem(recurso: String) = recursos.any { it.nome == recurso }

        /** Este addon atende [recurso] para este tipo e id (tipos e prefixos do recurso, ou os gerais do manifesto)? */
        fun atende(recurso: String, tipo: String, id: String): Boolean {
            val r = recursos.firstOrNull { it.nome == recurso } ?: return false
            val tipos = r.tipos ?: this.tipos
            if (tipos.isNotEmpty() && tipo !in tipos) return false
            val pref = r.prefixos ?: prefixos ?: return true
            return pref.any { id.startsWith(it) }
        }
    }

    sealed class Leitura {
        data class Ok(val m: Manifesto) : Leitura()
        data class Recusado(val motivo: Motivo) : Leitura()
    }
    enum class Motivo { INVALIDO, P2P, ADULTO, PRECISA_CONFIGURAR, SEM_RECURSO_UTIL, ENDERECO }

    // ---------------------------------------------------------------- endereço

    /**
     * O endereço base do addon a partir do que a pessoa colou: aceita `https://x/manifest.json`, `https://x/` e o
     * `stremio://x/manifest.json` que os sites dos addons usam no botão "Install" (vira https). Só http(s). Null = inválido.
     * O que vier depois do "?" (a configuração ou a chave de alguns addons) fica no fim da base, e [juntar] o leva para o
     * fim de cada pedido, como o Stremio. Antes a base saía "x/manifest.json?k=v" e nenhum pedido chegava (caça 24/12/2026).
     */
    fun base(colado: String): String? {
        var u = colado.trim()
        if (u.startsWith("stremio://", ignoreCase = true)) u = "https://" + u.substring("stremio://".length)
        if (!u.startsWith("https://", ignoreCase = true) && !u.startsWith("http://", ignoreCase = true)) return null
        u = u.substringBefore('#')
        val consulta = u.substringAfter('?', "").let { if (it.isEmpty()) "" else "?$it" }
        u = u.substringBefore('?').removeSuffix("/manifest.json")
        // O servidor sai antes de tirar a "/" do fim: em "https:///", tirar antes deixava "https:" e o teste passava.
        val host = u.substringAfter("://").substringBefore('/')
        u = u.trimEnd('/') + consulta
        if (host.isEmpty() || ' ' in u) return null
        return u
    }

    fun urlManifesto(base: String) = juntar(base, "/manifest.json")

    /** [caminho] no fim do endereço da base, antes do "?..." dela. */
    private fun juntar(base: String, caminho: String): String = base.indexOf('?').let { i ->
        if (i < 0) base + caminho else base.substring(0, i) + caminho + base.substring(i)
    }

    /** Codifica um pedaço do caminho como o Stremio (encodeURIComponent). */
    fun cod(s: String): String = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")
        .replace("%21", "!").replace("%27", "'").replace("%28", "(").replace("%29", ")").replace("%7E", "~").replace("%2A", "*")

    /** `/{recurso}/{tipo}/{id}[/{extras}].json`; extras na ordem dada, "chave=valor&...". */
    fun url(base: String, recurso: String, tipo: String, id: String, extras: List<Pair<String, String>> = emptyList()): String {
        val e = if (extras.isEmpty()) "" else "/" + extras.joinToString("&") { (k, v) -> "${cod(k)}=${cod(v)}" }
        return juntar(base, "/$recurso/${cod(tipo)}/${cod(id)}$e.json")
    }

    // ---------------------------------------------------------------- manifesto

    /** Os textos não vazios de uma lista (null e "" saem). */
    private fun lista(a: List<String?>?): List<String> = a.orEmpty().mapNotNull { it?.takeIf { s -> s.isNotBlank() } }

    fun lerManifesto(texto: String): Leitura {
        val o = TmdbJson.top(texto, AddonManifest.serializer()) ?: return Leitura.Recusado(Motivo.INVALIDO)
        val id = o.id.orEmpty(); val nome = o.name.orEmpty()
        if (id.isBlank() || nome.isBlank()) return Leitura.Recusado(Motivo.INVALIDO)
        val bh = o.behaviorHints
        if (bh?.p2p == true) return Leitura.Recusado(Motivo.P2P)
        if (bh?.adult == true) return Leitura.Recusado(Motivo.ADULTO)
        if (bh?.configurationRequired == true) return Leitura.Recusado(Motivo.PRECISA_CONFIGURAR)
        val tipos = lista(o.types)
        val prefixos = o.idPrefixes?.let { lista(it) }
        val rs = o.resources as? JsonArray ?: emptyList()
        val recursos = rs.mapNotNull { r ->
            when {
                r is JsonPrimitive && r.isString -> Recurso(r.content, null, null)
                r is JsonObject -> AddonJson.objeto(r, AddonResource.serializer())?.let { res ->
                    res.name.orEmpty().takeIf { it.isNotBlank() }?.let { Recurso(it, res.types?.let(::lista), res.idPrefixes?.let(::lista)) }
                }
                else -> null
            }
        }
        val catalogos = o.catalogs.orEmpty().mapNotNull { c ->
            c ?: return@mapNotNull null
            val t = c.type.orEmpty(); val cid = c.id.orEmpty()
            if (t.isBlank() || cid.isBlank()) return@mapNotNull null
            val nomesEx = ArrayList<String>(); val obrig = ArrayList<String>(); var generos = emptyList<String>()
            for (e in c.extra.orEmpty()) {
                e ?: continue
                val n = e.name.orEmpty().takeIf { it.isNotBlank() } ?: continue
                nomesEx += n
                if (e.isRequired == true) obrig += n
                if (n == "genre") generos = lista(e.options)
            }
            // Formato antigo: extraSupported / extraRequired.
            nomesEx += lista(c.extraSupported).filter { it !in nomesEx }
            obrig += lista(c.extraRequired).filter { it !in obrig }
            CatalogoDecl(t, cid, c.name.orEmpty().ifBlank { cid }, nomesEx, obrig, generos)
        }
        val m = Manifesto(id, o.version.orEmpty(), nome, o.description.orEmpty(), o.logo.orEmpty(), tipos, prefixos,
            recursos, catalogos, p2p = false, adulto = false, configuracaoObrigatoria = false)
        // Só eventos (player/library) ou nada que a Sofaly use: não instala.
        // Na reserva da Play (PlayPolicy.Power.ADDON_STREAMS) um add-on só de `stream` também não tem o que fazer.
        if (recursosUteis(BuildConfig.PLAY).none { m.tem(it) }) return Leitura.Recusado(Motivo.SEM_RECURSO_UTIL)
        return Leitura.Ok(m)
    }

    // ---------------------------------------------------------------- catálogo e ficha

    data class Item(val id: String, val tipo: String, val nome: String, val poster: String, val fundo: String,
                    val ano: String, val sinopse: String, val nota: String, val generos: List<String>)

    data class Video(val id: String, val titulo: String, val temporada: Int, val episodio: Int, val lancado: String,
                     val sinopse: String, val miniatura: String)

    data class Ficha(val item: Item, val videos: List<Video>, val duracao: String)

    private fun item(o: AddonMeta, tipoPadrao: String): Item? {
        val id = o.id?.takeIf { it.isNotBlank() } ?: return null
        val nome = o.name?.takeIf { it.isNotBlank() } ?: return null
        return Item(id, o.type.orEmpty().ifBlank { tipoPadrao }, nome, httpOuVazio(o.poster),
            httpOuVazio(o.background), o.releaseInfo.orEmpty().ifBlank { o.year.orEmpty() },
            o.description.orEmpty(), o.imdbRating?.takeIf { it != "null" }.orEmpty(), lista(o.genres))
    }

    private fun httpOuVazio(u: String?): String = u?.takeIf { it.startsWith("https://") || it.startsWith("http://") }.orEmpty()

    fun lerCatalogo(texto: String, tipo: String): List<Item> {
        val a = TmdbJson.top(texto, AddonCatalogReply.serializer())?.metas ?: return emptyList()
        return a.take(MAX_ITENS_CATALOGO).mapNotNull { it?.let { o -> item(o, tipo) } }.distinctBy { it.id }
    }

    fun lerFicha(texto: String, tipo: String): Ficha? {
        val o = TmdbJson.top(texto, AddonMetaReply.serializer())?.meta ?: return null
        val it = item(o, tipo) ?: return null
        val videos = o.videos.orEmpty().mapNotNull { v ->
            v ?: return@mapNotNull null
            val vid = v.id?.takeIf { s -> s.isNotBlank() } ?: return@mapNotNull null
            Video(vid, v.title.orEmpty().ifBlank { v.name.orEmpty() }, v.season ?: v.seasonNumber ?: 0,
                v.episode ?: v.number ?: 0, v.released.orEmpty(), v.overview.orEmpty(), httpOuVazio(v.thumbnail))
        }.sortedWith(compareBy({ if (it.temporada == 0) Int.MAX_VALUE else it.temporada }, { it.episodio }))
        return Ficha(it, videos, o.runtime.orEmpty())
    }

    /** O episódio depois de [id] na ordem da ficha (temporadas em ordem, especiais no fim). Null = era o último. */
    fun proximo(videos: List<Video>, id: String): Video? {
        val i = videos.indexOfFirst { it.id == id }
        if (i < 0) return null
        val prox = videos.getOrNull(i + 1) ?: return null
        // Do fim da última temporada não pula para os especiais (temporada 0): especial não é "o próximo".
        return prox.takeUnless { it.temporada == 0 && videos[i].temporada != 0 }
    }

    /** Id do vídeo de um episódio no padrão do Stremio para ids do IMDb: `tt123:1:2` (série, temporada, episódio). */
    fun idEpisodio(serie: String, temporada: Int, episodio: Int) = "$serie:$temporada:$episodio"

    // ---------------------------------------------------------------- fontes e legendas

    data class Fonte(val url: String, val nome: String, val descricao: String, val cabecalhos: Map<String, String>,
                     val grupoMaratona: String, val arquivo: String)

    data class Legenda(val url: String, val idioma: String, val id: String)

    /**
     * Fontes tocáveis: só `url` http(s). Tudo o mais (infoHash, nzbUrl, ytId, externalUrl, arquivos) fica de fora. Os
     * cabeçalhos de `behaviorHints.proxyHeaders.request` seguem (alguns servidores pedem User-Agent).
     */
    fun lerFontes(texto: String): List<Fonte> {
        val a = TmdbJson.top(texto, AddonStreamsReply.serializer())?.streams as? JsonArray ?: return emptyList()
        val saida = ArrayList<Fonte>()
        for (cru in a) {
            val obj = AddonJson.eObjeto(cru) ?: continue
            if ("infoHash" in obj || "nzbUrl" in obj) continue   // presente, até null: é torrent/usenet
            val s = AddonJson.objeto(obj, AddonStream.serializer()) ?: continue
            val u = s.url.orEmpty()
            if (!urlDeMidiaPermitida(u)) continue
            val bh = s.behaviorHints
            val req = AddonJson.eObjeto(bh?.proxyHeaders?.request)
            val cab = HashMap<String, String>()
            req?.forEach { (k, v) -> AddonJson.texto(v)?.takeIf { it.isNotEmpty() && cabecalhoPermitido(k) }?.let { cab[k] = it } }
            val titulo = s.title.orEmpty()
            saida += Fonte(u, s.name.orEmpty().ifBlank { titulo.lineSequence().firstOrNull().orEmpty() },
                s.description.orEmpty().ifBlank { titulo }, cab, bh?.bingeGroup.orEmpty(), bh?.filename.orEmpty())
            if (saida.size >= MAX_FONTES) break
        }
        return saida.distinctBy { it.url }
    }

    /**
     * URL de stream ou legenda que um add-on manda tocar (segurança, 08/12/2026): só `http://` e `https://` (nada de
     * file:, content:, intent:, javascript:) e nunca um host local ou da rede da casa (roteador, câmera, painel de outra
     * TV, o próprio aparelho): um add-on de fora não pode mandar a TV buscar coisa de dentro de casa. Não resolve nome
     * (um nome público que aponte para IP de casa não é pego: rebinding de DNS, limite conhecido). Pura.
     */
    fun urlDeMidiaPermitida(u: String): Boolean {
        if (!(u.startsWith("https://") || u.startsWith("http://"))) return false
        val minusculo = u.lowercase()
        return !br.paulo.tvlauncher.cast.CastCompat.isPrivateHost(minusculo) && !emCgnat(minusculo)
    }

    /**
     * 100.64.0.0/10 (CGNAT, RFC 6598): é onde moram os endereços do Tailscale, que a própria TV usa no túnel do MCP; um
     * add-on não pode mandar a TV buscar coisa dos outros aparelhos da tailnet do dono. `CastCompat.isPrivateHost` não
     * cobre esta faixa (o Cast a trata como internet), por isso a checagem fica aqui. Aceita as formas curtas e em
     * hexa/octal que `CastCompat.ipv4Valor` entende. Pura.
     */
    fun emCgnat(urlMinuscula: String): Boolean {
        val host = br.paulo.tvlauncher.cast.CastCompat.hostOf(urlMinuscula) ?: return false
        val n = br.paulo.tvlauncher.cast.CastCompat.ipv4Valor(host) ?: return false
        return (n ushr 22) == 0x191L   // 100.64.0.0/10 = 0x64400000..0x647FFFFF
    }

    /** Cabeçalhos que um addon pode pedir: nunca os que mexem com sessão ou destino (Cookie, Host, Authorization...). */
    fun cabecalhoPermitido(nome: String): Boolean = nome.lowercase() in setOf("user-agent", "referer", "origin", "accept-language")

    /**
     * A legenda de um add-on no idioma da TV (proposta 3, 03/12/2026). Os add-ons usam o código de 3 letras ("por", "pob",
     * "eng"); [Idioma.normalizar] leva os dois lados ao mesmo código de 2. Mantém a ordem do add-on (ele já põe a melhor
     * primeiro). Pura.
     */
    fun legendasNoIdioma(lista: List<Legenda>, idioma: String): List<Legenda> {
        val alvo = Idioma.normalizar(idioma) ?: return emptyList()
        return lista.filter { Idioma.normalizar(it.idioma) == alvo }
    }

    fun lerLegendas(texto: String): List<Legenda> {
        val a = TmdbJson.top(texto, AddonSubtitlesReply.serializer())?.subtitles ?: return emptyList()
        return a.mapNotNull { s ->
            s ?: return@mapNotNull null
            val u = s.url?.takeIf { urlDeMidiaPermitida(it) } ?: return@mapNotNull null
            Legenda(u, s.lang.orEmpty(), s.id.orEmpty())
        }.distinctBy { it.url }
    }

    /**
     * Para o próximo episódio: a fonte do mesmo "grupo de maratona" (mesmo addon e qualidade) da que tocou, como o Stremio
     * faz com `bingeGroup`. Sem grupo igual: null (a pessoa escolhe de novo).
     */
    fun mesmaMaratona(fontes: List<Fonte>, grupo: String): Fonte? =
        if (grupo.isEmpty()) null else fontes.firstOrNull { it.grupoMaratona == grupo }

    // ---------------------------------------------------------------- guardar

    data class Instalado(val base: String, val m: Manifesto)

    fun paraJson(lista: List<Instalado>): String = JSONArray().apply {
        lista.forEach { put(JSONObject().put("base", it.base).put("manifesto", manifestoJson(it.m))) }
    }.toString()

    fun deJson(texto: String?): List<Instalado> {
        val a = runCatching { JSONArray(texto ?: return emptyList()) }.getOrNull() ?: return emptyList()
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val b = base(o.optText("base")) ?: return@mapNotNull null
            (lerManifesto(o.optJSONObject("manifesto")?.toString() ?: return@mapNotNull null) as? Leitura.Ok)?.let { Instalado(b, it.m) }
        }.distinctBy { it.base }.take(MAX_ADDONS)
    }

    /** O manifesto de volta em JSON (o mesmo formato do protocolo, para [lerManifesto] reler). */
    fun manifestoJson(m: Manifesto): JSONObject = JSONObject().apply {
        put("id", m.id); put("version", m.versao); put("name", m.nome); put("description", m.descricao); put("logo", m.logo)
        put("types", JSONArray(m.tipos)); m.prefixos?.let { put("idPrefixes", JSONArray(it)) }
        put("resources", JSONArray().apply {
            m.recursos.forEach { r ->
                put(JSONObject().put("name", r.nome).apply {
                    r.tipos?.let { put("types", JSONArray(it)) }; r.prefixos?.let { put("idPrefixes", JSONArray(it)) }
                })
            }
        })
        put("catalogs", JSONArray().apply {
            m.catalogos.forEach { c ->
                put(JSONObject().put("type", c.tipo).put("id", c.id).put("name", c.nome).put("extra", JSONArray().apply {
                    c.extras.forEach { e ->
                        put(JSONObject().put("name", e).put("isRequired", e in c.obrigatorios).apply {
                            if (e == "genre" && c.generos.isNotEmpty()) put("options", JSONArray(c.generos))
                        })
                    }
                }))
            }
        })
    }

    /** Instala (ou atualiza, se a base já existe) respeitando o limite. Null = cheio. */
    fun instalar(lista: List<Instalado>, novo: Instalado): List<Instalado>? {
        val sem = lista.filter { it.base != novo.base && it.m.id != novo.m.id }
        if (sem.size >= MAX_ADDONS) return null
        return sem + novo
    }
}

/**
 * Ficha de ids `tt…` sem Cinemeta (que usa dados do IMDb, proibidos aqui por licença): o TMDB acha o título pelo id
 * (/find, external_source=imdb_id) e dá temporadas e episódios. Do IMDb só passa o número do id. Puro (AddonsProtocoloTest).
 */
object AddonsTmdb {
    private const val IMAGEM = "https://image.tmdb.org/t/p/"
    private fun imagem(caminho: String?, tam: String): String =
        caminho?.takeIf { it.matches(Regex("/[A-Za-z0-9_-]+\\.(jpg|png)")) }?.let { "$IMAGEM$tam$it" }.orEmpty()

    fun urlFind(chave: String, imdb: String, idioma: String): String? {
        if (!InfoExterna.idImdbValido(imdb)) return null
        return InfoExterna.tmdbUrl("/find/$imdb", chave, linkedMapOf("external_source" to "imdb_id", "language" to idioma))
    }

    data class Achado(val tmdb: Int, val serie: Boolean, val item: AddonsProtocolo.Item)

    /** O título que o /find achou; [tipo] = "series" prefere tv_results, senão movie_results. */
    fun lerFind(json: String, imdb: String, tipo: String): Achado? {
        val o = TmdbJson.top(json, TmdbFind.serializer()) ?: return null
        val ordem = if (tipo == "series") listOf(true, false) else listOf(false, true)
        for (ehSerie in ordem) {
            val r = (if (ehSerie) o.tvResults else o.movieResults)?.getOrNull(0) ?: continue
            val nome = (if (ehSerie) r.name else r.title).orEmpty()
            if (nome.isBlank()) continue
            val data = (if (ehSerie) r.firstAirDate else r.releaseDate).orEmpty()
            return Achado(r.id ?: 0, ehSerie, AddonsProtocolo.Item(imdb, if (ehSerie) "series" else "movie", nome,
                imagem(r.posterPath, "w342"), imagem(r.backdropPath, "w780"), data.take(4), r.overview.orEmpty(), "", emptyList()))
        }
        return null
    }

    fun urlSerie(chave: String, id: Int, idioma: String) = InfoExterna.tmdbUrl("/tv/$id", chave, linkedMapOf("language" to idioma))
    fun urlTemporada(chave: String, id: Int, temporada: Int, idioma: String) =
        InfoExterna.tmdbUrl("/tv/$id/season/$temporada", chave, linkedMapOf("language" to idioma))

    /** Números das temporadas (a 0, de especiais, vai para o fim). */
    fun lerTemporadas(json: String): List<Int> =
        TmdbJson.top(json, TmdbShowSeasons.serializer())?.seasons.orEmpty().mapNotNull { it?.let { t -> (t.number ?: -1).takeIf { n -> n >= 0 } } }
            .distinct().sortedBy { if (it == 0) Int.MAX_VALUE else it }

    /** Episódios de uma temporada, com o id de vídeo do Stremio (`tt…:T:E`), que é o que os addons de fonte esperam. */
    fun lerEpisodios(json: String, imdb: String, temporada: Int): List<AddonsProtocolo.Video> =
        TmdbJson.top(json, TmdbSeasonEpisodes.serializer())?.episodes.orEmpty().mapNotNull { e ->
            if (e == null) return@mapNotNull null
            val n = (e.number ?: -1).takeIf { it > 0 } ?: return@mapNotNull null
            AddonsProtocolo.Video(AddonsProtocolo.idEpisodio(imdb, temporada, n), e.name.orEmpty(), temporada, n,
                e.airDate.orEmpty(), e.overview.orEmpty(), imagem(e.stillPath, "w300"))
        }
}
