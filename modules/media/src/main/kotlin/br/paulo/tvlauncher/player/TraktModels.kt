package br.paulo.tvlauncher.player

import br.paulo.tvlauncher.weather.TolerantList
import br.paulo.tvlauncher.weather.TolerantObject
import br.paulo.tvlauncher.weather.TolerantStringList
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray

/**
 * As respostas do Trakt que a ficha do plano Básico lê ([TraktDetails]), tipadas (refatoração G, 02/12/2026); antes eram
 * JSONObject campo a campo. Só os campos usados, com as mesmas regras tolerantes do TMDB ([TmdbModels]): campo do tipo
 * errado = ausente, item de lista que não é objeto = pulado. Texto null já era vazio antes (TraktDetails.txt), então
 * aqui não há diferença de propósito. Golden: TraktJsonTest, contra o leitor antigo.
 */
@Serializable class TraktIds(val trakt: TmInt = null, val tmdb: TmInt = null, val imdb: TmText = null)

/** Um filme ou série do Trakt (busca e /search/tmdb com extended=full). */
@Serializable class TraktItem(
    val title: TmText = null,
    @SerialName("original_title") val originalTitle: TmText = null,
    val year: TmInt = null,
    @Serializable(with = TraktIdsSer::class) val ids: TraktIds? = null,
    val overview: TmText = null,
    val status: TmText = null,
    val trailer: TmText = null,
    val certification: TmText = null,
)

/** Um resultado de busca: a nota da busca e o item no campo com o nome do tipo. */
@Serializable class TraktSearchHit(
    val score: TmNumber = null,
    @Serializable(with = TraktItemSer::class) val movie: TraktItem? = null,
    @Serializable(with = TraktItemSer::class) val show: TraktItem? = null,
) {
    fun item(serie: Boolean): TraktItem? = if (serie) show else movie
}

@Serializable class TraktTranslation(val title: TmText = null, val overview: TmText = null, val country: TmText = null)

@Serializable class TraktPerson(val name: TmText = null)

/** Alguém do elenco ou da equipe: o cargo vem em [job] (antigo) ou em [jobs]. */
@Serializable class TraktCredit(
    val job: TmText = null,
    @Serializable(with = TolerantStringList::class) val jobs: List<String?>? = null,
    @Serializable(with = TraktPersonSer::class) val person: TraktPerson? = null,
)

@Serializable class TraktCrew(@Serializable(with = TraktCreditListSer::class) val directing: List<TraktCredit?>? = null)

@Serializable class TraktPeople(
    @Serializable(with = TraktCreditListSer::class) val cast: List<TraktCredit?>? = null,
    @Serializable(with = TraktCrewSer::class) val crew: TraktCrew? = null,
)

/** Um episódio (próximo episódio, episódio) ou uma temporada ([number]). */
@Serializable class TraktEpisode(
    val season: TmInt = null,
    val number: TmInt = null,
    val title: TmText = null,
    val overview: TmText = null,
    @SerialName("first_aired") val firstAired: TmText = null,
)

object TraktIdsSer : TolerantObject<TraktIds>(TraktIds.serializer())
object TraktItemSer : TolerantObject<TraktItem>(TraktItem.serializer())
object TraktPersonSer : TolerantObject<TraktPerson>(TraktPerson.serializer())
object TraktCrewSer : TolerantObject<TraktCrew>(TraktCrew.serializer())
object TraktCreditListSer : TolerantList<TraktCredit>(TraktCredit.serializer())

object TraktJson {
    /** A lista de cima de uma resposta; null se o texto não é uma lista JSON (o JSONArray(texto) de antes lançava). */
    fun lista(texto: String): JsonArray? = RatingJson.raiz(texto) as? JsonArray

    /** O item [i] da lista lido como [s] se for objeto (o optJSONObject(i) de antes); senão null. */
    fun <T> item(a: JsonArray, i: Int, s: kotlinx.serialization.KSerializer<T>): T? = TmdbJson.objeto(a.getOrNull(i), s)
}
