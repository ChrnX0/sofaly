package br.paulo.tvlauncher.weather

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * A resposta da WeatherAPI forecast.json (pelo api.sofaly.tv: só location, current e forecast) em modelos tipados
 * (refatoração G, 02/12/2026), no lugar dos getters do JSONObject. Só os campos que o [WeatherApiSource.converter] lê.
 *
 * Nenhum campo derruba a leitura por vir com o tipo errado (o conversor antigo, com opt*, só ignorava aquele valor):
 * - número: Double?/Int? tolerantes ([TolerantDouble]/[TolerantInt]): ausente, null ou estranho = null, e o conversor
 *   põe o mesmo padrão que o optDouble/optInt de antes dava;
 * - texto (tz_id, date, time): [TolerantString], como o optString;
 * - objeto (location, current, forecast, day, condition, air_quality): wrong kind = null ([TolerantObject]), como o
 *   optJSONObject; onde o antigo usava getJSONObject (current, forecast, day de um dia usado) o conversor lança;
 * - lista (forecastday, hour): wrong kind = null ([TolerantList]); um ITEM que não é objeto vira null na lista e o
 *   conversor lança só onde o antigo chamava getJSONObject(i): em qualquer item de forecastday, e nas horas de um dia
 *   usado (dia pulado não olha as horas, como antes).
 * Conferido pelo WeatherApiSourceTest contra a saída gravada do conversor antigo (weatherapi-brasilia-ouro-*.json).
 */
typealias WaNumber = @Serializable(with = TolerantDouble::class) Double?
typealias WaInt = @Serializable(with = TolerantInt::class) Int?
typealias WaText = @Serializable(with = TolerantString::class) String?

@Serializable class WaResponse(
    @Serializable(with = WaLocationSer::class) val location: WaLocation? = null,
    @Serializable(with = WaCurrentSer::class) val current: WaCurrent? = null,
    @Serializable(with = WaForecastSer::class) val forecast: WaForecast? = null,
)

@Serializable class WaLocation(@SerialName("tz_id") val tzId: WaText = null)

@Serializable class WaCurrent(
    @SerialName("temp_c") val tempC: WaNumber = null,
    @SerialName("temp_f") val tempF: WaNumber = null,
    @SerialName("feelslike_c") val feelslikeC: WaNumber = null,
    @SerialName("feelslike_f") val feelslikeF: WaNumber = null,
    val humidity: WaNumber = null,
    @Serializable(with = WaConditionSer::class) val condition: WaCondition? = null,
    @SerialName("precip_mm") val precipMm: WaNumber = null,
    @SerialName("pressure_mb") val pressureMb: WaNumber = null,
    @SerialName("wind_kph") val windKph: WaNumber = null,
    @SerialName("wind_degree") val windDegree: WaNumber = null,
    @SerialName("is_day") val isDay: WaNumber = null,
    @Serializable(with = WaAirQualitySer::class) @SerialName("air_quality") val airQuality: WaAirQuality? = null,
)

/** forecastday: item null = item que não era objeto (o antigo lançava no getJSONObject(i)). */
@Serializable class WaForecast(@Serializable(with = WaForecastDaysSer::class) val forecastday: List<WaForecastDay?>? = null)

@Serializable class WaForecastDay(
    val date: WaText = null,
    @Serializable(with = WaDaySer::class) val day: WaDay? = null,
    /** Item null = hora que não era objeto (o antigo lançava no getJSONObject(j), só nos dias usados). */
    @Serializable(with = WaHoursSer::class) val hour: List<WaHour?>? = null,
)

@Serializable class WaDay(
    @SerialName("maxtemp_c") val maxtempC: WaNumber = null,
    @SerialName("maxtemp_f") val maxtempF: WaNumber = null,
    @SerialName("mintemp_c") val mintempC: WaNumber = null,
    @SerialName("mintemp_f") val mintempF: WaNumber = null,
    @SerialName("daily_chance_of_rain") val dailyChanceOfRain: WaNumber = null,
    @SerialName("totalprecip_mm") val totalprecipMm: WaNumber = null,
    @Serializable(with = WaConditionSer::class) val condition: WaCondition? = null,
)

@Serializable class WaHour(
    val time: WaText = null,
    @SerialName("temp_c") val tempC: WaNumber = null,
    @SerialName("temp_f") val tempF: WaNumber = null,
    @Serializable(with = WaConditionSer::class) val condition: WaCondition? = null,
    @SerialName("chance_of_rain") val chanceOfRain: WaNumber = null,
    @SerialName("wind_kph") val windKph: WaNumber = null,
    @SerialName("vis_km") val visKm: WaNumber = null,
    @SerialName("dewpoint_c") val dewpointC: WaNumber = null,
    @SerialName("dewpoint_f") val dewpointF: WaNumber = null,
    val uv: WaNumber = null,
)

@Serializable class WaCondition(val code: WaInt = null)

@Serializable class WaAirQuality(
    @SerialName("pm2_5") val pm25: WaNumber = null,
    val pm10: WaNumber = null,
)

// Leitores tolerantes de cada objeto/lista (ver o KDoc no topo).
object WaLocationSer : TolerantObject<WaLocation>(WaLocation.serializer())
object WaCurrentSer : TolerantObject<WaCurrent>(WaCurrent.serializer())
object WaForecastSer : TolerantObject<WaForecast>(WaForecast.serializer())
object WaDaySer : TolerantObject<WaDay>(WaDay.serializer())
object WaConditionSer : TolerantObject<WaCondition>(WaCondition.serializer())
object WaAirQualitySer : TolerantObject<WaAirQuality>(WaAirQuality.serializer())
object WaForecastDaysSer : TolerantList<WaForecastDay>(WaForecastDay.serializer())
object WaHoursSer : TolerantList<WaHour>(WaHour.serializer())

object WeatherApiJson {
    /**
     * Texto da resposta -> modelo, ou null se não for um objeto JSON (o caller trata como resposta estranha, como o
     * JSONObject(corpo) que lançava). Pega qualquer Exception: nada da leitura escapa do [WeatherApiSource.previsao].
     */
    fun parse(text: String): WaResponse? = try {
        ApiJson.json.decodeFromString(WaResponse.serializer(), text)
    } catch (e: Exception) {
        null
    }
}
