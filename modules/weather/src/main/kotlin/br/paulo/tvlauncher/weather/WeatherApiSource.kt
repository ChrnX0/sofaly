package br.paulo.tvlauncher.weather

import android.util.Log
import br.paulo.tvlauncher.alarm.FaixaDias
import br.paulo.tvlauncher.optText
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import org.json.JSONArray
import org.json.JSONObject

/**
 * Previsão do plano Pro (19/11/2026): WeatherAPI.com, pedida ao NOSSO servidor (GET api.sofaly.tv/v1/weather, ver
 * server/api/src/weather.js), porque os termos dela proíbem a chave dentro do app. Traz o que o MET Norway (Básico) não
 * tem fora da Escandinávia: chance de chuva de verdade por hora e qualidade do ar.
 *
 * Como o [ClimaMet], CONVERTE a resposta para o formato que o resto do código já lê da Open-Meteo (current / hourly /
 * daily, horas locais "2026-11-19T15:00"), com um bloco a mais: "air_quality": {"us_aqi": N}.
 *
 * Campos usados (li em weatherapi.com/docs/forecast-api e /docs/realtime-api em 19/11/2026): hour.time, temp_c/temp_f,
 * condition.code, chance_of_rain, wind_kph, vis_km, dewpoint_c/f, uv; day.maxtemp_c, mintemp_c, daily_chance_of_rain,
 * totalprecip_mm, condition.code; current.temp_c, feelslike_c, humidity, precip_mm, pressure_mb, wind_kph, wind_degree.
 * hour.time no formato "2026-11-16 20:00": verificado na resposta real no teste de chuva de 16/11 (PR #171).
 * air_quality.pm2_5 / pm10: NÃO verifiquei o nome dos campos (a página não lista); sem eles o cartão do ar some.
 * Códigos de tempo: a tabela oficial weatherapi.com/docs/weather_conditions.json (60 códigos, lida em 19/11/2026).
 */
object WeatherApiSource {
    private const val TAG = "TvLauncher.WeatherApi"
    const val URL_BASE = "https://api.sofaly.tv/v1/weather"
    /** Exigido no plano Free da WeatherAPI (weatherapi.com/terms.aspx); a tela de Previsão mostra quando os dados vêm dela. */
    const val FONTE = "weatherapi.com"

    private val chamada = SofalyWeatherCall(URL_BASE, TAG)

    fun emPausa(agora: Long = System.currentTimeMillis()) = chamada.emPausa(agora)

    /** Só para o teste de telas (ver [ClimaMet.esquecerCache]). */
    fun esquecerCache() = chamada.esquecerCache()

    /** Previsão do ponto no formato da Open-Meteo, ou null (sem servidor, sem chave, resposta estranha). Fora da thread da tela. */
    fun previsao(lat: Double, lon: Double, desdeAgora: Boolean, dias: Int = FaixaDias.DIAS): JSONObject? {
        if (emPausa()) return null
        // Sem "days": o servidor sempre devolve todos os dias do plano (uma entrada de cache por lugar); [converter] corta.
        val corpo = chamada.buscar(lat, lon) ?: return null
        // JSON tipado (02/12/2026): texto que não é um objeto JSON dá null, como o JSONObject(corpo) que lançava (o parse
        // pega qualquer Exception; nada escapa daqui).
        val wa = WeatherApiJson.parse(corpo) ?: run { Log.w(TAG, "formato estranho: leitura"); return null }
        return try {
            converter(wa, System.currentTimeMillis(), lat, lon, dias, desdeAgora, WeatherConfig.USAR_FAHRENHEIT)
        } catch (e: Exception) {
            Log.w(TAG, "formato estranho: ${e.javaClass.simpleName}")
            null
        }
    }

    // ---------------------------------------------------------------- lógica pura (WeatherApiSourceTest)

    /** Quantos dias a previsão convertida tem. */
    fun dias(j: JSONObject): Int = j.optJSONObject("daily")?.optJSONArray("time")?.length() ?: 0

    /**
     * O plano Free da WeatherAPI dá 3 dias e a tela mostra [FaixaDias.DIAS]: os dias (e horas) que faltam vêm do MET
     * Norway, no mesmo formato. Só entra o que é DEPOIS do último dia/hora da WeatherAPI; o "agora" e o ar ficam dela.
     */
    fun completar(wa: JSONObject, met: JSONObject?): JSONObject {
        if (met == null) return wa
        for (bloco in listOf("daily", "hourly")) {
            val a = wa.optJSONObject(bloco) ?: continue
            val b = met.optJSONObject(bloco) ?: continue
            val tA = a.optJSONArray("time") ?: continue
            val tB = b.optJSONArray("time") ?: continue
            val ultimo = if (tA.length() > 0) tA.optText(tA.length() - 1) else ""
            val chaves = a.keys().asSequence().toList()
            if (chaves.any { b.optJSONArray(it)?.length() != tB.length() }) continue   // formato diferente: não mistura
            for (i in 0 until tB.length()) {
                if (tB.optText(i) <= ultimo) continue
                for (k in chaves) a.getJSONArray(k).put(b.getJSONArray(k).get(i))
            }
        }
        return wa
    }

    /** Código da WeatherAPI -> código WMO (o que IconesClima e o resto do código entendem). Desconhecido = nublado. */
    fun codigoWmo(codigo: Int): Int = when (codigo) {
        1000 -> 0
        1003 -> 2
        1006, 1009 -> 3
        in 1012..1048, 1135 -> 45   // névoa, poeira, fumaça: o ícone de neblina (visibilidade baixa)
        1147 -> 48
        1063, 1180, 1240 -> 80
        1150, 1153 -> 51
        1072, 1168 -> 56
        1171 -> 57
        1183 -> 61
        1186, 1189 -> 63
        1192, 1195 -> 65
        1243 -> 81
        1246 -> 82
        1198, 1069, 1204, 1249 -> 66
        1201, 1207, 1252 -> 67
        1066, 1210, 1213 -> 71
        1216, 1219, 1114 -> 73
        1222, 1225, 1117 -> 75
        1237, 1261, 1264 -> 77
        1255 -> 85
        1258 -> 86
        1087, 1273, 1276, 1279, 1282 -> 95
        else -> 3
    }

    /**
     * Índice americano de qualidade do ar (0-500) pelas partículas, a mesma régua do us_aqi da Open-Meteo: o pior entre
     * PM2.5 e PM10 (faixas da EPA, PM2.5 revisado em 2024). Null se nenhum dos dois veio.
     */
    fun aqiAmericano(pm25: Double?, pm10: Double?): Int? {
        fun escala(c: Double, faixas: List<DoubleArray>): Int? {
            if (c.isNaN() || c < 0) return null
            val f = faixas.firstOrNull { c <= it[1] } ?: return 500
            return Math.round((f[3] - f[2]) / (f[1] - f[0]) * (c - f[0]) + f[2]).toInt()
        }
        val p25 = listOf(doubleArrayOf(0.0, 9.0, 0.0, 50.0), doubleArrayOf(9.1, 35.4, 51.0, 100.0), doubleArrayOf(35.5, 55.4, 101.0, 150.0),
            doubleArrayOf(55.5, 125.4, 151.0, 200.0), doubleArrayOf(125.5, 225.4, 201.0, 300.0), doubleArrayOf(225.5, 325.4, 301.0, 500.0))
        val p10 = listOf(doubleArrayOf(0.0, 54.0, 0.0, 50.0), doubleArrayOf(55.0, 154.0, 51.0, 100.0), doubleArrayOf(155.0, 254.0, 101.0, 150.0),
            doubleArrayOf(255.0, 354.0, 151.0, 200.0), doubleArrayOf(355.0, 424.0, 201.0, 300.0), doubleArrayOf(425.0, 604.0, 301.0, 500.0))
        // Valor entre duas faixas (ex. 9,05): vale a de cima, arredondando a concentração como a EPA manda (1 casa / inteiro).
        val a = pm25?.let { escala(Math.floor(it * 10) / 10, p25) }
        val b = pm10?.let { escala(Math.floor(it), p10) }
        return listOfNotNull(a, b).maxOrNull()
    }

    /**
     * Resposta (já pelo nosso servidor, já tipada por [WeatherApiJson.parse]) -> JSON no formato da Open-Meteo. As horas
     * da WeatherAPI já vêm no fuso do lugar. [agoraMs] vem de fora para o teste ser determinístico.
     *
     * Saída igual à do conversor antigo (JSONObject + opt*), conferida pelo WeatherApiSourceTest contra a saída gravada
     * dele (weatherapi-brasilia-ouro-*.json, inclusive com campos faltando e com objetos/listas do tipo errado): cada
     * padrão abaixo é o que o optDouble/optInt de antes dava. Onde o antigo lançava, este também lança e quem chama
     * devolve null: sem current ou forecast/forecastday (ou do tipo errado), lista de dias vazia, item de forecastday
     * que não é objeto, dia usado sem "day" (objeto), hora de um dia usado que não é objeto, sem máxima/mínima, sem
     * temperatura agora. Nenhum NaN/infinito chega a um JSONArray/JSONObject (o Android lança).
     *
     * Diferenças de propósito (todas trocam "previsão inteira caía" ou um valor sem sentido por algo usável):
     * - número escrito como texto "NaN"/"Infinity" (ou 1e400): vale o padrão do campo. Antes: nos campos Double o
     *   optDouble devolvia NaN/infinito e o put lançava (a previsão caía; no feelslike, NaN virava o padrão e infinito
     *   caía; na temperatura/orvalho da hora, infinito entrava na lista e o toString do JSON inteiro dava null, agora a
     *   hora fica null); nos campos Int o optInt NÃO lançava, dava 0 (NaN) ou Int.MAX_VALUE (Infinity); no pm2_5/
     *   pm10, infinito dava índice 500 e agora o valor é ignorado. vis_km enorme (que vira infinito em metros) idem.
     * - "date": null: o dia é pulado. Antes virava o texto "null", passava no filtro de hoje e o parse da data lançava.
     * - "tz_id": null: fuso do aparelho, como sem o campo. Antes virava o texto "null" (TimeZone desconhecido = GMT).
     * - JSON fora da norma (o nosso servidor só manda o JSON.stringify, então nada disto chega à TV): comentários, texto
     *   depois do objeto, BOM, ";" ou "=>" entre campos, vírgula sobrando numa lista e escape inválido agora são recusados
     *   (resposta estranha = null); aspas simples viram parte do texto (a chave 'x' não é a chave x); NaN, Infinity e
     *   1e400 sem aspas agora são aceitos e valem o padrão; 010 vale 10 (antes 8, octal) e 0x10 vale o padrão (antes 16).
     * - inteiro fora do Int (3000000000) em humidity, wind_degree, is_day, chance_of_rain, daily_chance_of_rain: vale
     *   Int.MAX_VALUE/MIN_VALUE (antes dava a volta, ex.: -1294967296).
     * - objeto/lista num campo de texto (date, time, tz_id): os dois leem o JSON dele como texto (inválido), mas o
     *   texto não é idêntico ao do org.json (barra escapada, 1.0 x 1); só muda o lixo, nunca o que é válido.
     */
    fun converter(wa: WaResponse, agoraMs: Long, lat: Double, lon: Double, dias: Int, desdeAgora: Boolean, fahrenheit: Boolean): JSONObject {
        val fuso = wa.location?.tzId?.takeIf { it.isNotBlank() }?.let { TimeZone.getTimeZone(it) } ?: TimeZone.getDefault()
        val local = SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.US).apply { timeZone = fuso }
        val soDia = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = fuso }
        val horaAgora = local.format(java.util.Date(agoraMs)).take(13) + ":00"
        val hoje = soDia.format(java.util.Date(agoraMs))
        fun escolher(c: Double?, f: Double?) = if (fahrenheit) f else c
        // Hora sem temperatura/orvalho: null na lista (caça 02/12/2026: JSONArray.put(NaN) lançava e a previsão inteira caía).
        fun ouNull(v: Double?): Any = v ?: JSONObject.NULL
        fun codigo(c: WaCondition?) = codigoWmo(c?.code ?: 0)

        val cur = requireNotNull(wa.current) { "WeatherAPI sem current" }
        val diasA = requireNotNull(wa.forecast?.forecastday) { "WeatherAPI sem forecastday" }
        require(diasA.isNotEmpty()) { "WeatherAPI sem dias" }

        val hTempo = JSONArray(); val hTemp = JSONArray(); val hChance = JSONArray(); val hCod = JSONArray()
        val hVento = JSONArray(); val hVis = JSONArray(); val hOrv = JSONArray(); val hUv = JSONArray()
        val dTempo = JSONArray(); val dMax = JSONArray(); val dMin = JSONArray(); val dCod = JSONArray(); val dChance = JSONArray()
        val dNascer = JSONArray(); val dPor = JSONArray(); val dMm = JSONArray()
        var usados = 0
        for (item in diasA) {
            val fd = requireNotNull(item) { "WeatherAPI: item de forecastday não é objeto" }   // o getJSONObject(i) lançava
            val data = fd.date.orEmpty()
            if (data < hoje || usados >= dias) continue
            usados++
            val day = requireNotNull(fd.day) { "WeatherAPI: dia sem day" }
            // Sem máxima/mínima o antigo punha NaN e o put lançava (a previsão caía); continua caindo, sem passar por NaN.
            dTempo.put(data)
            dMax.put(requireNotNull(escolher(day.maxtempC, day.maxtempF)) { "WeatherAPI: dia sem máxima" })
            dMin.put(requireNotNull(escolher(day.mintempC, day.mintempF)) { "WeatherAPI: dia sem mínima" })
            dCod.put(codigo(day.condition))
            dChance.put(day.dailyChanceOfRain?.toInt() ?: 0); dMm.put(day.totalprecipMm ?: 0.0)
            val meioDia = soDia.parse(data)!!.time + 12 * 3_600_000L
            val sol = Astronomia.nascerEPor(meioDia, lat, lon, fuso)
            dNascer.put(sol?.let { local.format(java.util.Date(it.first)) } ?: "${data}T06:00")
            dPor.put(sol?.let { local.format(java.util.Date(it.second)) } ?: "${data}T18:00")
            val horas = fd.hour ?: continue
            for (itemH in horas) {
                val h = requireNotNull(itemH) { "WeatherAPI: hora não é objeto" }   // o getJSONObject(j) lançava
                val t = h.time.orEmpty().replace(' ', 'T').take(16)
                if (t.length != 16 || (desdeAgora && t < horaAgora)) continue
                hTempo.put(t); hTemp.put(ouNull(escolher(h.tempC, h.tempF))); hChance.put(h.chanceOfRain?.toInt() ?: 0)
                hCod.put(codigo(h.condition))
                // vis_km absurdo (> 1e305) estouraria para infinito ao virar metros: fica o padrão, como sem o campo.
                hVento.put(h.windKph ?: 0.0); hVis.put(h.visKm?.let { it * 1000 }?.takeIf { it.isFinite() } ?: 10000.0)
                hOrv.put(ouNull(escolher(h.dewpointC, h.dewpointF))); hUv.put(h.uv ?: 0.0)
            }
        }

        val tempAgora = requireNotNull(escolher(cur.tempC, cur.tempF)) { "WeatherAPI sem temperatura agora" }
        val current = JSONObject()
            .put("time", horaAgora)
            .put("temperature_2m", tempAgora)
            .put("apparent_temperature", escolher(cur.feelslikeC, cur.feelslikeF) ?: tempAgora)
            .put("relative_humidity_2m", cur.humidity?.toInt() ?: 0)
            .put("weather_code", codigo(cur.condition))
            .put("precipitation", cur.precipMm ?: 0.0)
            .put("pressure_msl", cur.pressureMb ?: 1013.0)
            .put("wind_speed_10m", cur.windKph ?: 0.0)
            .put("wind_direction_10m", cur.windDegree?.toInt() ?: 0)
            .put("is_day", cur.isDay?.toInt() ?: if (Astronomia.alturaSol(agoraMs, lat, lon) > 0) 1 else 0)
        val aqi = cur.airQuality?.let { aqiAmericano(it.pm25, it.pm10) }
        return JSONObject()
            .put("current", current)
            .put("hourly", JSONObject().put("time", hTempo).put("temperature_2m", hTemp).put("precipitation_probability", hChance)
                .put("weather_code", hCod).put("wind_speed_10m", hVento).put("visibility", hVis).put("dew_point_2m", hOrv).put("uv_index", hUv))
            .put("daily", JSONObject().put("time", dTempo).put("temperature_2m_max", dMax).put("temperature_2m_min", dMin)
                .put("weather_code", dCod).put("precipitation_probability_max", dChance).put("sunrise", dNascer).put("sunset", dPor)
                .put("precipitation_sum", dMm))
            .also { if (aqi != null) it.put("air_quality", JSONObject().put("us_aqi", aqi)) }
            .put("fonte", FONTE)
    }
}
