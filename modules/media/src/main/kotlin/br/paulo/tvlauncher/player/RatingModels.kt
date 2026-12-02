package br.paulo.tvlauncher.player

import br.paulo.tvlauncher.weather.ApiJson
import br.paulo.tvlauncher.weather.TolerantObject
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * As notas da comunidade que lemos do Trakt (busca por id do TMDB) e do Simkl (ficha e arquivos prontos), tipadas
 * (refatoração G, 02/12/2026); antes eram JSONObject campo a campo em [InfoExterna]. Mesmas regras dos [TmdbModels]:
 * nenhum campo derruba a leitura, objeto do tipo errado = ausente. Golden: RatingJsonTest, contra o leitor antigo.
 */

/** Nota e votos, o mesmo par no Trakt (dentro de "movie"/"show") e no Simkl ("ratings.simkl"). */
@Serializable class RatingVotes(val rating: TmNumber = null, val votes: TmInt = null)

/** Um resultado de /search/tmdb do Trakt: o tipo e o título no campo com o nome do tipo. */
@Serializable class TraktHit(
    val type: TmText = null,
    @Serializable(with = RatingVotesSer::class) val movie: RatingVotes? = null,
    @Serializable(with = RatingVotesSer::class) val show: RatingVotes? = null,
)

/** O bloco "ratings" do Simkl; o "imdb" que vem junto nem é lido (dado do IMDb, uso comercial proibido). */
@Serializable class SimklRatings(@Serializable(with = RatingVotesSer::class) val simkl: RatingVotes? = null)

/** Os ids de um título do Simkl: o TMDB vem como texto ("1148540"); o id do Simkl, em simkl_id ou simkl. */
@Serializable class SimklIds(
    val tmdb: TmText = null,
    @SerialName("simkl_id") val simklId: TmInt = null,
    val simkl: TmInt = null,
)

/** Um título do Simkl (ficha /movies/{id} ou /tv/{id}, ou item de arquivo pronto). */
@Serializable class SimklTitle(
    @Serializable(with = SimklRatingsSer::class) val ratings: SimklRatings? = null,
    @Serializable(with = SimklIdsSer::class) val ids: SimklIds? = null,
    @SerialName("anime_type") val animeType: TmText = null,
)

object RatingVotesSer : TolerantObject<RatingVotes>(RatingVotes.serializer())
object SimklRatingsSer : TolerantObject<SimklRatings>(SimklRatings.serializer())
object SimklIdsSer : TolerantObject<SimklIds>(SimklIds.serializer())

object RatingJson {
    /** A raiz de uma resposta; null se o texto nem é JSON (o JSONObject/JSONArray de antes lançava). */
    fun raiz(texto: String): JsonElement? = runCatching { ApiJson.json.parseToJsonElement(texto) }.getOrNull()

    /** Os itens que são objeto de uma lista, na ordem (o optJSONObject(i) de antes pulava o resto). */
    fun <T> objetos(a: JsonArray, s: kotlinx.serialization.KSerializer<T>): List<T> =
        a.mapNotNull { (it as? JsonObject)?.let { o -> ApiJson.json.decodeFromJsonElement(s, o) } }
}
