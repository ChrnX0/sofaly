package br.paulo.tvlauncher.weather

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull

/**
 * Os boletins METAR do aviationweather.gov (api/data/metar?format=json) em modelos tipados (refatoração G, 02/12/2026;
 * golden em MetarJsonTest contra o leitor antigo de JSONObject). Só os campos que o [ClimaFontes] lê.
 */
@Serializable class MetarReport(
    @Serializable(TolerantLong::class) val obsTime: Long? = null,
    @Serializable(TolerantDouble::class) val lat: Double? = null,
    @Serializable(TolerantDouble::class) val lon: Double? = null,
    @Serializable(TolerantString::class) val wxString: String? = null,
    @Serializable(MetarCloudList::class) val clouds: List<MetarCloud?>? = null,
)

@Serializable class MetarCloud(@Serializable(TolerantString::class) val cover: String? = null)

object MetarCloudList : TolerantList<MetarCloud>(MetarCloud.serializer())

/**
 * O que o aeroporto mediu: [temp] já na unidade pedida, [umidade] relativa em % (null sem o ponto de orvalho),
 * [fenomeno] = código WMO do tempo observado ([Metar.fenomeno]), [nuvens] = código WMO da nebulosidade (1 poucas,
 * 2 parcial, 3 nublado) e [km] até a estação.
 */
data class MetarReading(val temp: Int, val umidade: Int?, val fenomeno: Int?, val nuvens: Int, val km: Double)

object MetarJson {
    /**
     * O boletim da estação MAIS PERTO de ([lat], [lon]) entre os de no máximo 90 min (relógio [agoraS]) que trazem a
     * temperatura. null se a resposta não é lista, nenhum serve ou a temperatura/orvalho da escolhida não é número (como
     * antes: o getDouble lançava e o boletim inteiro era descartado; a escolha vem antes da conferência).
     */
    fun ler(texto: String, lat: Double, lon: Double, agoraS: Long, fahrenheit: Boolean): MetarReading? {
        val lista = runCatching { ApiJson.json.parseToJsonElement(texto) }.getOrNull() as? JsonArray ?: return null
        class Item(val raw: JsonObject, val r: MetarReport, val km: Double)
        val escolhido = lista.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            // "temp" presente (mesmo null) entra, como o has("temp") de antes; null derruba lá embaixo.
            if ("temp" !in o) return@mapNotNull null
            val r = ApiJson.json.decodeFromJsonElement(MetarReport.serializer(), o)
            if ((agoraS - (r.obsTime ?: 0L)) / 60 > 90) return@mapNotNull null
            Item(o, r, Localizacao.km(lat, lon, r.lat ?: Double.NaN, r.lon ?: Double.NaN))
        }.minByOrNull { it.km } ?: return null
        val celsius = numero(escolhido.raw["temp"]) ?: return null
        // Umidade relativa pela fórmula de Magnus: compara a pressão de vapor no ponto de orvalho com a da temperatura.
        val umidade = if ("dewp" in escolhido.raw) {
            val orvalho = numero(escolhido.raw["dewp"]) ?: return null
            val vapor = { t: Double -> Math.exp(17.625 * t / (243.04 + t)) }
            Math.round(100 * vapor(orvalho) / vapor(celsius)).toInt().coerceIn(0, 100)
        } else null
        val temp = Math.round(if (fahrenheit) celsius * 9 / 5 + 32 else celsius).toInt()
        // Sem os grupos "VC" (vizinhança): ver Metar.kt. Null explícito = sem fenômeno (o optString dava "null", que também não era nada).
        val fenomeno = Metar.fenomeno(escolhido.r.wxString.orEmpty())
        // Nebulosidade: a camada mais cheia. CAVOK/sem camadas = nada abaixo de 1500 m; nuvens altas podem existir, por
        // isso vira "poucas nuvens" e não "céu limpo".
        var nuvens = 1
        for (c in escolhido.r.clouds.orEmpty()) nuvens = maxOf(nuvens, when (c?.cover) { "SCT" -> 2; "BKN", "OVC" -> 3; else -> 1 })
        return MetarReading(temp, umidade, fenomeno, nuvens, escolhido.km)
    }

    /** Como o getDouble do JSONObject: número, ou texto que é número; o resto (null, booleano, objeto, lista) = null. */
    private fun numero(e: JsonElement?): Double? = (e as? JsonPrimitive)?.takeIf { it !is JsonNull }?.doubleOrNull
}
