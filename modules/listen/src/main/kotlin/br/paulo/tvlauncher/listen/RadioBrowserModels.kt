package br.paulo.tvlauncher.listen

import br.paulo.tvlauncher.weather.ApiJson
import br.paulo.tvlauncher.weather.TolerantDouble
import br.paulo.tvlauncher.weather.TolerantInt
import br.paulo.tvlauncher.weather.TolerantString
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement

/**
 * O que lemos do radio-browser.info, tipado (refatoração G, 02/12/2026; antes era JSONObject campo a campo em [Radios]).
 * Só os campos usados; o resto da resposta é ignorado. Os campos são tolerantes como os opt* de antes (número entre
 * aspas vale o número, tipo errado vira o padrão), com uma diferença de propósito: null explícito num texto é vazio
 * (o optString dava o texto "null", que virava nome "null", país "null" ou id "null"). Golden: RadioBrowserJsonTest.
 */
@Serializable
class RbStation(
    @SerialName("stationuuid") @Serializable(TolerantString::class) val id: String? = null,
    @Serializable(TolerantString::class) val name: String? = null,
    @Serializable(TolerantString::class) val url: String? = null,
    @SerialName("url_resolved") @Serializable(TolerantString::class) val urlResolved: String? = null,
    @SerialName("countrycode") @Serializable(TolerantString::class) val countryCode: String? = null,
    /** Estado/região da emissora ("Rio Grande do Sul"): separa homônimas do mesmo país (a "Nativa" de RS e a de SP). */
    @Serializable(TolerantString::class) val state: String? = null,
    @Serializable(TolerantString::class) val tags: String? = null,
    @Serializable(TolerantInt::class) val bitrate: Int? = null,
    @Serializable(TolerantString::class) val codec: String? = null,
    @Serializable(TolerantString::class) val favicon: String? = null,
    @SerialName("geo_lat") @Serializable(TolerantDouble::class) val geoLat: Double? = null,
    @SerialName("geo_long") @Serializable(TolerantDouble::class) val geoLong: Double? = null,
    /** 1 = a última checagem do catálogo tocou; ausente, null ou texto = não sabemos (conta como ok, como antes). */
    @SerialName("lastcheckok") @Serializable(TolerantInt::class) val lastCheckOk: Int? = null,
)

/** Um espelho de /json/servers. */
@Serializable
class RbServer(@Serializable(TolerantString::class) val name: String? = null)

/** Um país de /json/countries. */
@Serializable
class RbCountry(
    @Serializable(TolerantString::class) val name: String? = null,
    @SerialName("iso_3166_1") @Serializable(TolerantString::class) val iso: String? = null,
    @SerialName("countrycode") @Serializable(TolerantString::class) val countryCode: String? = null,
    @SerialName("stationcount") @Serializable(TolerantInt::class) val stationCount: Int? = null,
)

object RadioBrowserJson {
    /**
     * Os itens de uma lista da API. Item que não é objeto é pulado (como o optJSONObject de antes); resposta que não é
     * lista (ou texto quebrado) = vazio. Lança só se o texto nem for JSON, e quem chama pega.
     */
    inline fun <reified T> list(texto: String): List<T> {
        val a = ApiJson.parse(texto) as? JsonArray ?: return emptyList()
        return a.mapNotNull { e -> (e as? JsonObject)?.let { runCatching { ApiJson.json.decodeFromJsonElement<T>(it) }.getOrNull() } }
    }
}
