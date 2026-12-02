package br.paulo.tvlauncher.listen

import br.paulo.tvlauncher.weather.ApiJson
import br.paulo.tvlauncher.weather.TolerantList
import br.paulo.tvlauncher.weather.TolerantString
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * A resposta da busca e do "Em alta" de podcasts (api.sofaly.tv, Podcast Index por trás), tipada (refatoração G,
 * 02/12/2026; antes era JSONObject campo a campo em [PodcastBusca.ler]). Mesmas regras dos outros modelos: nenhum campo
 * derruba a leitura; null num texto é vazio (o optString dava o texto "null"). Golden: PodcastSearchJsonTest.
 */
@Serializable
class PodcastHit(
    @Serializable(TolerantString::class) val url: String? = null,
    @Serializable(TolerantString::class) val title: String? = null,
    @Serializable(TolerantString::class) val author: String? = null,
    @Serializable(TolerantString::class) val image: String? = null,
    /** Cru: ausente ou null = explícito (o "Em alta" não informa); presente, só true/"true" é true. */
    val explicit: JsonElement? = null,
    /** Cru: cada item vira texto (número = o que está escrito; null = vazio, e é pulado). */
    val categories: JsonElement? = null,
) {
    fun explicito(): Boolean {
        val e = explicit ?: return true
        if (e is JsonNull) return true
        return (e as? JsonPrimitive)?.content.equals("true", ignoreCase = true)   // como o optBoolean: true ou "true"
    }

    fun categorias(): List<String> = (categories as? JsonArray)?.map { c ->
        when (c) {
            is JsonNull -> ""
            is JsonPrimitive -> c.content
            else -> c.toString()
        }.trim()
    }?.filter { it.isNotEmpty() }.orEmpty()
}

@Serializable
class PodcastSearch(@Serializable(with = PodcastHitListSer::class) val feeds: List<PodcastHit?>? = null)

object PodcastHitListSer : TolerantList<PodcastHit>(PodcastHit.serializer())

object PodcastSearchJson {
    /** A resposta; null se o texto não é um objeto JSON (o JSONObject(texto) de antes lançava). */
    fun ler(texto: String): PodcastSearch? = runCatching {
        (ApiJson.json.parseToJsonElement(texto) as? JsonObject)?.let { ApiJson.json.decodeFromJsonElement(PodcastSearch.serializer(), it) }
    }.getOrNull()
}
