package br.paulo.tvlauncher.player

import br.paulo.tvlauncher.weather.ApiJson
import br.paulo.tvlauncher.weather.TolerantList
import br.paulo.tvlauncher.weather.TolerantObject
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.nullable
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * As respostas de sincronização que [SincronizarFilmes] lê (Trakt, Simkl e MDBList: listas, vistos, pausas, atividades,
 * biblioteca), tipadas (refatoração G, 02/12/2026); antes eram JSONObject campo a campo. Mesmas regras tolerantes do
 * TMDB ([TmdbModels]): campo do tipo errado = ausente; item de lista que não é objeto = null na lista (quem lê pula).
 * Diferença de propósito: null num campo de texto conta como ausente (o optString do Android dava o texto "null": um
 * status "null", uma lista chamada "null", o dono "null"). Golden: SyncJsonTest, contra o leitor antigo.
 */

/**
 * Id ou ano como o inteiro() de antes: número (truncado; inteiro fora do Int dá a volta, como o toInt do Long do
 * Android) ou texto com um inteiro (sem casas, espaços nas pontas valem); só maior que zero. O resto = null.
 */
object SyncId : KSerializer<Int?> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("SyncId", PrimitiveKind.INT).nullable

    override fun deserialize(decoder: Decoder): Int? {
        val e = (decoder as? JsonDecoder)?.decodeJsonElement() ?: return decoder.decodeInt().takeIf { it > 0 }
        val p = e as? JsonPrimitive ?: return null
        if (p is JsonNull) return null
        val n = if (p.isString) p.content.trim().toIntOrNull()
        else if (p.content == "true" || p.content == "false") null
        else p.content.toLongOrNull()?.toInt() ?: p.content.toDoubleOrNull()?.toInt()
        return n?.takeIf { it > 0 }
    }

    override fun serialize(encoder: Encoder, value: Int?) {
        if (value == null) encoder.encodeNull() else encoder.encodeInt(value)
    }
}

typealias SyncInt = @Serializable(with = SyncId::class) Int?

@Serializable class SyncIds(
    val tmdb: SyncInt = null,
    val imdb: TmText = null,
    val trakt: SyncInt = null,
    val simkl: SyncInt = null,
    @SerialName("simkl_id") val simklId: SyncInt = null,
    val slug: TmText = null,
)

/** Filme ou série (Trakt e Simkl: title/year; o MDBList usa o mesmo desenho por item). */
@Serializable class SyncMedia(
    @Serializable(SyncIdsObj::class) val ids: SyncIds? = null,
    val title: TmText = null,
    val year: SyncInt = null,
)

@Serializable class SyncEpisode(
    val season: TmInt = null,
    val number: TmInt = null,
    @SerialName("last_watched_at") val lastWatchedAt: TmText = null,
)

@Serializable class SyncSeason(val number: TmInt = null, @Serializable(SyncEpisodeList::class) val episodes: List<SyncEpisode?>? = null)

/**
 * Um item das respostas em lista: watchlist e itens de lista do Trakt ({type, movie|show}), /sync/watched ({movie|show,
 * seasons, reset_at}), /sync/playback ({progress, paused_at, id, movie | episode+show}) e /sync/all-items do Simkl
 * ({movie|show, status, datas}; com simkl_ids_only os ids podem vir soltos no item).
 */
@Serializable class SyncEntry(
    val type: TmText = null,
    @Serializable(SyncMediaObj::class) val movie: SyncMedia? = null,
    @Serializable(SyncMediaObj::class) val show: SyncMedia? = null,
    @Serializable(SyncEpisodeObj::class) val episode: SyncEpisode? = null,
    @Serializable(SyncSeasonList::class) val seasons: List<SyncSeason?>? = null,
    @Serializable(SyncIdsObj::class) val ids: SyncIds? = null,
    val progress: TmNumber = null,
    @SerialName("paused_at") val pausedAt: TmText = null,
    val id: TmLong = null,
    @SerialName("last_watched_at") val lastWatchedAt: TmText = null,
    @SerialName("reset_at") val resetAt: TmText = null,
    val status: TmText = null,
    @SerialName("added_to_watchlist_at") val addedToWatchlistAt: TmText = null,
)

/** Um usuário do Trakt dentro de uma lista curtida (só o slug importa). */
@Serializable class SyncUser(@Serializable(SyncIdsObj::class) val ids: SyncIds? = null)

/** Uma lista do Trakt: /users/me/lists. */
@Serializable class TraktListInfo(
    val name: TmText = null,
    @SerialName("item_count") val itemCount: TmInt = null,
    @Serializable(SyncIdsObj::class) val ids: SyncIds? = null,
    @Serializable(SyncUserObj::class) val user: SyncUser? = null,
)

/** Uma curtida do Trakt: /users/me/likes/lists ({liked_at, type, list}). */
@Serializable class TraktLike(@Serializable(TraktListInfoObj::class) val list: TraktListInfo? = null)

/** Um grupo de datas de /sync/last_activities (Trakt) ou /sync/activities (Simkl). */
@Serializable class SyncActivityGroup(
    @SerialName("watched_at") val watchedAt: TmText = null,
    @SerialName("paused_at") val pausedAt: TmText = null,
    @SerialName("updated_at") val updatedAt: TmText = null,
    @SerialName("watchlisted_at") val watchlistedAt: TmText = null,
    val plantowatch: TmText = null,
    val completed: TmText = null,
    val watching: TmText = null,
    val playback: TmText = null,
    @SerialName("removed_from_list") val removedFromList: TmText = null,
)

@Serializable class SyncActivities(
    val all: TmText = null,
    @Serializable(SyncActivityGroupObj::class) val movies: SyncActivityGroup? = null,
    @Serializable(SyncActivityGroupObj::class) val episodes: SyncActivityGroup? = null,
    @Serializable(SyncActivityGroupObj::class) val shows: SyncActivityGroup? = null,
    @Serializable(SyncActivityGroupObj::class) val watchlist: SyncActivityGroup? = null,
    @Serializable(SyncActivityGroupObj::class) val lists: SyncActivityGroup? = null,
    @Serializable(SyncActivityGroupObj::class) @SerialName("tv_shows") val tvShows: SyncActivityGroup? = null,
    @Serializable(SyncActivityGroupObj::class) val anime: SyncActivityGroup? = null,
)

/** /sync/all-items do Simkl: as três listas (anime conta como série). */
@Serializable class SimklLibrary(
    @Serializable(SyncEntryList::class) val movies: List<SyncEntry?>? = null,
    @Serializable(SyncEntryList::class) val shows: List<SyncEntry?>? = null,
    @Serializable(SyncEntryList::class) val anime: List<SyncEntry?>? = null,
)

/** Uma lista do MDBList: /lists/user, /lists/top, /lists/search e /lists/liked. */
@Serializable class MdblistListInfo(
    val id: SyncInt = null,
    val name: TmText = null,
    val items: TmInt = null,
    @SerialName("user_name") val userName: TmText = null,
)

@Serializable class MdblistLiked(@Serializable(MdblistListInfoList::class) val lists: List<MdblistListInfo?>? = null)

/** Um item de /lists/{id}/items do MDBList. */
@Serializable class MdblistItem(
    val rank: TmInt = null,
    val title: TmText = null,
    @SerialName("imdb_id") val imdbId: TmText = null,
    @SerialName("release_year") val releaseYear: SyncInt = null,
    @Serializable(SyncIdsObj::class) val ids: SyncIds? = null,
)

@Serializable class MdblistItems(
    @Serializable(MdblistItemList::class) val movies: List<MdblistItem?>? = null,
    @Serializable(MdblistItemList::class) val shows: List<MdblistItem?>? = null,
)

object SyncIdsObj : TolerantObject<SyncIds>(SyncIds.serializer())
object SyncMediaObj : TolerantObject<SyncMedia>(SyncMedia.serializer())
object SyncEpisodeObj : TolerantObject<SyncEpisode>(SyncEpisode.serializer())
object SyncEpisodeList : TolerantList<SyncEpisode>(SyncEpisode.serializer())
object SyncSeasonList : TolerantList<SyncSeason>(SyncSeason.serializer())
object SyncUserObj : TolerantObject<SyncUser>(SyncUser.serializer())
object TraktListInfoObj : TolerantObject<TraktListInfo>(TraktListInfo.serializer())
object SyncActivityGroupObj : TolerantObject<SyncActivityGroup>(SyncActivityGroup.serializer())
object SyncEntryList : TolerantList<SyncEntry>(SyncEntry.serializer())
object MdblistListInfoList : TolerantList<MdblistListInfo>(MdblistListInfo.serializer())
object MdblistItemList : TolerantList<MdblistItem>(MdblistItem.serializer())

object SyncJson {
    /**
     * Uma resposta que é uma lista no topo, item a item ([s]; o que não é objeto vira null). null se o texto não é uma
     * lista JSON (o JSONArray(texto) de antes lançava).
     */
    fun <T : Any> lista(texto: String, s: KSerializer<T>): List<T?>? {
        val a = runCatching { ApiJson.json.parseToJsonElement(texto) }.getOrNull() as? JsonArray ?: return null
        return a.map { e -> (e as? JsonObject)?.let { runCatching { ApiJson.json.decodeFromJsonElement(s, it) }.getOrNull() } }
    }
}
