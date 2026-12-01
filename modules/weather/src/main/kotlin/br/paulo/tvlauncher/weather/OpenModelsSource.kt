package br.paulo.tvlauncher.weather

import android.util.Log
import br.paulo.tvlauncher.alarm.FaixaDias
import org.json.JSONArray
import org.json.JSONObject

/**
 * Previsão do plano Básico (24/11/2026, aprovado pelo Paulo): CONSENSO de 4 modelos abertos (ECMWF IFS, ECMWF AIFS,
 * GFS, ICON), pedida ao NOSSO servidor (GET api.sofaly.tv/v1/weather/open, ver server/api/src/weatherOpen.js).
 *
 * Por quê: no teste de 24/11 (30 aeroportos x 60 dias, conferido com o METAR) a fração dos modelos que preveem chuva
 * acertou "chove amanhã?" mais do que qualquer modelo sozinho (HSS 0,55; o MET Norway usa o ECMWF aqui, 0,44).
 * Detalhes: clima-alternativas.md, seção 11, nos arquivos do projeto.
 *
 * O servidor já devolve o formato da Open-Meteo (current / hourly / daily em horas locais): temperatura e céu do
 * ECMWF IFS, "precipitation_probability" = % dos modelos com chuva. Aqui só corta (a partir de agora, [dias] dias),
 * converte para °F se for o caso e marca a [FONTE] (a tela de Previsão mostra o crédito que a licença CC BY pede).
 * Servidor sem os modelos (503) ou fora do ar: null, e a TV usa o MET Norway (pausa como o [WeatherApiSource]).
 */
object OpenModelsSource {
    private const val TAG = "TvLauncher.OpenModels"
    const val URL_BASE = "https://api.sofaly.tv/v1/weather/open"
    const val FONTE = "open-models"

    private val chamada = SofalyWeatherCall(URL_BASE, TAG)

    fun emPausa(agora: Long = System.currentTimeMillis()) = chamada.emPausa(agora)

    /** Só para o teste de telas (ver [ClimaMet.esquecerCache]). */
    fun esquecerCache() = chamada.esquecerCache()

    /** Previsão do ponto no formato da Open-Meteo, ou null. Fora da thread da tela. */
    fun previsao(lat: Double, lon: Double, desdeAgora: Boolean, dias: Int = FaixaDias.DIAS): JSONObject? {
        if (emPausa()) return null
        val corpo = chamada.buscar(lat, lon) ?: return null
        return try {
            ajustar(JSONObject(corpo), dias, desdeAgora, WeatherConfig.USAR_FAHRENHEIT)
        } catch (e: Exception) {
            Log.w(TAG, "formato estranho: ${e.javaClass.simpleName}")
            null
        }
    }

    // ---------------------------------------------------------------- lógica pura (OpenModelsSourceTest)

    private val TEMPERATURAS = setOf("temperature_2m", "apparent_temperature", "dew_point_2m", "temperature_2m_max", "temperature_2m_min")

    /**
     * Corta e converte a resposta do servidor. [desdeAgora] = o "hourly" começa na hora cheia de "current.time" (como o
     * MET e a WeatherAPI fazem); senão, à meia-noite de hoje. "daily" fica com [dias] dias; "hourly", até o fim deles.
     */
    fun ajustar(j: JSONObject, dias: Int, desdeAgora: Boolean, fahrenheit: Boolean): JSONObject {
        val current = j.getJSONObject("current")
        val hourly = j.getJSONObject("hourly")
        val daily = j.getJSONObject("daily")
        val dTempo = daily.getJSONArray("time")
        val nDias = minOf(dias, dTempo.length())
        val fimDia = dTempo.getString(nDias - 1)                       // último dia que fica ("2026-11-24")
        val horaAgora = current.getString("time").take(13)              // "2026-11-24T10"
        val hTempo = hourly.getJSONArray("time")
        val manter = (0 until hTempo.length()).filter { i ->
            val t = hTempo.getString(i)
            t.take(10) <= fimDia && (!desdeAgora || t.take(13) >= horaAgora)
        }
        fun f(v: Any?): Any? = if (fahrenheit && v is Number) Math.round((v.toDouble() * 9 / 5 + 32) * 10) / 10.0 else v
        fun cortar(bloco: JSONObject, indices: List<Int>) = JSONObject().also { novo ->
            for (k in bloco.keys()) {
                val a = bloco.optJSONArray(k) ?: continue
                novo.put(k, JSONArray().also { b ->
                    for (i in indices) b.put((if (k in TEMPERATURAS) f(a.opt(i)) else a.opt(i)) ?: JSONObject.NULL)
                })
            }
        }
        val novoAgora = JSONObject()
        for (k in current.keys()) novoAgora.put(k, if (k in TEMPERATURAS) f(current.opt(k)) else current.opt(k))
        return JSONObject()
            .put("current", novoAgora)
            .put("hourly", cortar(hourly, manter))
            .put("daily", cortar(daily, (0 until nDias).toList()))
            .put("fonte", FONTE)
    }
}
