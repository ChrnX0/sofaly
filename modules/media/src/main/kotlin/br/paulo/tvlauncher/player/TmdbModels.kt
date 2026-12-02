package br.paulo.tvlauncher.player

import br.paulo.tvlauncher.weather.ApiJson
import br.paulo.tvlauncher.weather.TolerantBoolean
import br.paulo.tvlauncher.weather.TolerantDouble
import br.paulo.tvlauncher.weather.TolerantInt
import br.paulo.tvlauncher.weather.TolerantList
import br.paulo.tvlauncher.weather.TolerantObject
import br.paulo.tvlauncher.weather.TolerantString
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import br.paulo.tvlauncher.weather.TolerantStringList
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * As respostas do TMDB que lemos (busca, detalhe, coleção), tipadas (refatoração G, 02/12/2026); antes eram
 * JSONObject campo a campo em [InfoExterna]. Só os campos usados. Como os opt* de antes, nenhum campo derruba a leitura:
 * número/texto/booleano tolerantes, objeto ou lista do tipo errado = ausente, item de lista que não é objeto = pulado.
 * Diferença de propósito: null num campo de texto é vazio (o optString dava o texto "null", que virava a sinopse "null").
 * Golden: TmdbJsonTest, contra o leitor antigo.
 */
typealias TmText = @Serializable(with = TolerantString::class) String?
typealias TmInt = @Serializable(with = TolerantInt::class) Int?
typealias TmNumber = @Serializable(with = TolerantDouble::class) Double?
typealias TmBool = @Serializable(with = TolerantBoolean::class) Boolean?

/** Um resultado da busca ou uma parte da coleção (filme usa title/release_date; série, name/first_air_date). */
@Serializable class TmdbItem(
    val id: TmInt = null,
    val title: TmText = null,
    val name: TmText = null,
    @SerialName("original_title") val originalTitle: TmText = null,
    @SerialName("original_name") val originalName: TmText = null,
    @SerialName("release_date") val releaseDate: TmText = null,
    @SerialName("first_air_date") val firstAirDate: TmText = null,
    val popularity: TmNumber = null,
    /** Só em /search/multi e /person/{id}/combined_credits: "movie", "tv" ou "person". */
    @SerialName("media_type") val mediaType: TmText = null,
    @SerialName("poster_path") val posterPath: TmText = null,
    @SerialName("backdrop_path") val backdropPath: TmText = null,
    val overview: TmText = null,
)

/** /find/{imdb}?external_source=imdb_id ([AddonsTmdb.lerFind]). */
@Serializable class TmdbFind(
    @SerialName("movie_results") @Serializable(with = TmdbItemsSer::class) val movieResults: List<TmdbItem?>? = null,
    @SerialName("tv_results") @Serializable(with = TmdbItemsSer::class) val tvResults: List<TmdbItem?>? = null,
)

/** Uma temporada em /tv/{id} ([AddonsTmdb.lerTemporadas]). */
@Serializable class TmdbSeasonRef(@SerialName("season_number") val number: TmInt = null)

@Serializable class TmdbShowSeasons(@Serializable(with = TmdbSeasonRefListSer::class) val seasons: List<TmdbSeasonRef?>? = null)

/** /tv/{id}/season/{s}: os episódios ([AddonsTmdb.lerEpisodios]). */
@Serializable class TmdbSeasonEpisodes(@Serializable(with = TmdbEpisodeListSer::class) val episodes: List<TmdbEpisode?>? = null)

@Serializable class TmdbSearch(@Serializable(with = TmdbItemsSer::class) val results: List<TmdbItem?>? = null)

@Serializable class TmdbCollection(@Serializable(with = TmdbItemsSer::class) val parts: List<TmdbItem?>? = null)

/** Pessoa do elenco (cast) ou da equipe (crew, com o cargo em [job]); gênero e coleção usam id/name também. */
@Serializable class TmdbNamed(val id: TmInt = null, val name: TmText = null, val job: TmText = null)

@Serializable class TmdbCredits(
    @Serializable(with = TmdbNamedListSer::class) val cast: List<TmdbNamed?>? = null,
    @Serializable(with = TmdbNamedListSer::class) val crew: List<TmdbNamed?>? = null,
)

@Serializable class TmdbExternalIds(@SerialName("imdb_id") val imdbId: TmText = null)

@Serializable class TmdbNextEpisode(
    @SerialName("air_date") val airDate: TmText = null,
    @SerialName("season_number") val season: TmInt = null,
    @SerialName("episode_number") val episode: TmInt = null,
)

@Serializable class TmdbVideo(
    val key: TmText = null,
    val site: TmText = null,
    val type: TmText = null,
    @SerialName("iso_639_1") val language: TmText = null,
    val official: TmBool = null,
)

@Serializable class TmdbVideos(@Serializable(with = TmdbVideoListSer::class) val results: List<TmdbVideo?>? = null)

@Serializable class TmdbDetail(
    val id: TmInt = null,
    @SerialName("imdb_id") val imdbId: TmText = null,
    val overview: TmText = null,
    @SerialName("poster_path") val posterPath: TmText = null,
    @SerialName("in_production") val inProduction: TmBool = null,
    @SerialName("number_of_seasons") val seasons: TmInt = null,
    @SerialName("external_ids") @Serializable(with = TmdbExternalIdsSer::class) val externalIds: TmdbExternalIds? = null,
    @Serializable(with = TmdbCreditsSer::class) val credits: TmdbCredits? = null,
    @SerialName("aggregate_credits") @Serializable(with = TmdbCreditsSer::class) val aggregateCredits: TmdbCredits? = null,
    @Serializable(with = TmdbNamedListSer::class) val genres: List<TmdbNamed?>? = null,
    @SerialName("belongs_to_collection") @Serializable(with = TmdbNamedSer::class) val collection: TmdbNamed? = null,
    @SerialName("next_episode_to_air") @Serializable(with = TmdbNextEpisodeSer::class) val nextEpisode: TmdbNextEpisode? = null,
    @Serializable(with = TmdbVideosSer::class) val videos: TmdbVideos? = null,
)

/** /tv/{id}/season/{s}/episode/{e} ("Anteriormente", [ElencoTmdb.lerEpisodio]). */
@Serializable class TmdbEpisode(
    val name: TmText = null,
    val overview: TmText = null,
    @SerialName("episode_number") val number: TmInt = null,
    @SerialName("air_date") val airDate: TmText = null,
    @SerialName("still_path") val stillPath: TmText = null,
)

/** Um papel de série em aggregate_credits (o personagem fica aqui, não no ator). */
@Serializable class TmdbRole(val character: TmText = null)

/** Um ator do elenco ("Quem é esse ator?", [ElencoTmdb.lerElenco]). */
@Serializable class TmdbCastMember(
    val id: TmInt = null,
    val name: TmText = null,
    val character: TmText = null,
    @SerialName("profile_path") val profilePath: TmText = null,
    @Serializable(with = TmdbRoleListSer::class) val roles: List<TmdbRole?>? = null,
)

@Serializable class TmdbCast(@Serializable(with = TmdbCastListSer::class) val cast: List<TmdbCastMember?>? = null)

/** /person/{id}: os outros nomes da pessoa ([ElencoTmdb.lerNomeLatino]). */
@Serializable class TmdbPerson(
    @SerialName("also_known_as") @Serializable(with = TolerantStringList::class) val alsoKnownAs: List<String?>? = null,
)

/** /person/{id}/combined_credits: filmes e séries da pessoa, cada um com [TmdbItem.mediaType]. */
@Serializable class TmdbCombinedCredits(@Serializable(with = TmdbItemsSer::class) val cast: List<TmdbItem?>? = null)

/** Um serviço em watch/providers ([OndeAssistir.lerProvedores]). */
@Serializable class TmdbProvider(
    @SerialName("provider_name") val providerName: TmText = null,
    @SerialName("display_priority") val displayPriority: TmInt = null,
)

/** Os serviços de um país: assinatura, grátis e grátis com anúncio (aluguel e compra não são lidos). */
@Serializable class TmdbCountryProviders(
    @Serializable(with = TmdbProviderListSer::class) val flatrate: List<TmdbProvider?>? = null,
    @Serializable(with = TmdbProviderListSer::class) val free: List<TmdbProvider?>? = null,
    @Serializable(with = TmdbProviderListSer::class) val ads: List<TmdbProvider?>? = null,
)

/** watch/providers: [results] é país -> serviços; fica cru e só o país pedido é lido ([TmdbJson.objeto]). */
@Serializable class TmdbProviders(val results: JsonElement? = null)

object TmdbItemsSer : TolerantList<TmdbItem>(TmdbItem.serializer())
object TmdbSeasonRefListSer : TolerantList<TmdbSeasonRef>(TmdbSeasonRef.serializer())
object TmdbEpisodeListSer : TolerantList<TmdbEpisode>(TmdbEpisode.serializer())
object TmdbNamedListSer : TolerantList<TmdbNamed>(TmdbNamed.serializer())
object TmdbRoleListSer : TolerantList<TmdbRole>(TmdbRole.serializer())
object TmdbCastListSer : TolerantList<TmdbCastMember>(TmdbCastMember.serializer())
object TmdbProviderListSer : TolerantList<TmdbProvider>(TmdbProvider.serializer())
object TmdbVideoListSer : TolerantList<TmdbVideo>(TmdbVideo.serializer())
object TmdbNamedSer : TolerantObject<TmdbNamed>(TmdbNamed.serializer())
object TmdbCreditsSer : TolerantObject<TmdbCredits>(TmdbCredits.serializer())
object TmdbExternalIdsSer : TolerantObject<TmdbExternalIds>(TmdbExternalIds.serializer())
object TmdbNextEpisodeSer : TolerantObject<TmdbNextEpisode>(TmdbNextEpisode.serializer())
object TmdbVideosSer : TolerantObject<TmdbVideos>(TmdbVideos.serializer())

object TmdbJson {
    /** O objeto de cima de uma resposta; null se o texto não é um objeto JSON (o JSONObject(texto) de antes lançava). */
    fun <T> top(texto: String, s: KSerializer<T>): T? = runCatching {
        (ApiJson.json.parseToJsonElement(texto) as? JsonObject)?.let { ApiJson.json.decodeFromJsonElement(s, it) }
    }.getOrNull()

    /** [e] lido como [s] se for um objeto JSON (o optJSONObject de antes); senão null. */
    fun <T> objeto(e: JsonElement?, s: KSerializer<T>): T? =
        (e as? JsonObject)?.let { runCatching { ApiJson.json.decodeFromJsonElement(s, it) }.getOrNull() }
}
