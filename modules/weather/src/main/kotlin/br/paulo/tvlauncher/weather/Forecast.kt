package br.paulo.tvlauncher.weather

import br.paulo.tvlauncher.ClockAge
import android.content.Context
import br.paulo.tvlauncher.DicasClima
import br.paulo.tvlauncher.Http
import br.paulo.tvlauncher.optText
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.alarm.FaixaDias
import org.json.JSONObject
import kotlin.math.max
import kotlin.math.min

/**
 * A previsão completa (agora, hora a hora, dias, ar), dividida entre a tela do Clima e a home que adormece
 * (21/11/2026, Paulo: "a tela de descanso nada mais é do que a tela de clima, mas mais simplificada").
 *
 * Porquê: as duas telas mostram os mesmos números; buscar e converter em dois lugares deixaria uma dizendo 27° e a
 * outra 25° para o mesmo instante.
 * Como: [Forecast.load] busca (Open-Meteo, MET ou WeatherAPI, conforme o plano) e guarda o resultado na memória por
 * [CACHE_MS]; o descanso de tela, que abre muitas vezes por dia, reaproveita a busca do Clima em vez de ir à rede.
 */
class ForecastData(
    val ponto: Localizacao.Ponto,
    val agoraTexto: String,            // "2026-11-02T16:15" (hora local do lugar)
    val temp: Double, val sensacao: Double, var umidade: Int, var codigo: Int, val pressao: Double,   // var: o topo da HOME manda
    val vento: Double, val ventoDir: Int, val eDia: Boolean,
    val hTempo: List<String>, val hTemp: List<Double>, val hChuva: List<Int>, val hCodigo: List<Int>,
    val hVento: List<Double>, val hVisib: List<Double>, val hOrvalho: List<Double>, val hUv: List<Double>,
    val dData: List<String>, val dCodigo: List<Int>, val dMax: List<Double>, val dMin: List<Double>, val dChuva: List<Int>,
    val dNascer: List<String>, val dPoente: List<String>, val dChuvaMm: Double,
    val aqi: Int?,
    /** "weatherapi.com", "met.no" ou "" (Open-Meteo): a WeatherAPI pede o crédito na tela. */
    val fonte: String = "",
    /** Nuvens de agora em % (só a Open-Meteo manda; -1 = sem dado). */
    val nuvens: Int = -1,
) {
    /**
     * Ponto de orvalho de agora tirado da MESMA medida que a umidade do topo (24/11/2026: a tela dizia umidade 41% a
     * 34° e orvalho 22°, que juntos dariam ~70%; a umidade vinha do aeroporto e o orvalho do modelo). Null = usa o do modelo.
     */
    var orvalhoAgora: Double? = null

    /** O código do céu como o modelo mandou: [codigo] pode virar o do topo da HOME em [usarTopo], este não. */
    val codigoModelo: Int = codigo

    /** Quando [Forecast.load] buscou esta previsão (hora do sistema); 0 = não veio da rede (teste de telas). */
    var buscadaEm: Long = 0L

    /** Orvalho para mostrar agora: o da medida do topo, se houver; senão o do modelo na hora de agora. */
    fun orvalho(): Double = orvalhoAgora ?: hOrvalho.getOrElse(i0) { temp }

    /** Põe a umidade (e o céu) do topo e acerta o orvalho para concordar com ela. [tempTopo] na unidade do Config. */
    fun usarTopo(tempTopo: Int?, umidadeTopo: Int?, codigoTopo: Int?, fahrenheit: Boolean = WeatherConfig.USAR_FAHRENHEIT) {
        codigoTopo?.let { codigo = it }
        if (umidadeTopo == null) return
        umidade = umidadeTopo
        orvalhoAgora = Orvalho.de(tempTopo?.toDouble() ?: temp, umidadeTopo, fahrenheit)
    }

    /** Índice da hora de agora nas listas hora a hora. */
    val i0: Int get() = max(0, hTempo.indexOfFirst { it >= agoraTexto.substring(0, 13) + ":00" })

    fun eDiaNaHora(i: Int): Boolean { val di = min(i / 24, dNascer.size - 1); return hTempo[i] >= dNascer[di] && hTempo[i] < dPoente[di] }

    /** A entrada das regras da frase e das dicas ([DicasClima]), com a temperatura de agora corrigida pelo topo. */
    fun entrada(tempAgora: Int, chovendo: Boolean): DicasClima.Entrada {
        val i0 = i0; val fim = min(hTempo.size, i0 + 24); val hoje = agoraTexto.substring(0, 10)
        val maxHoje = max(Math.round(dMax[0]).toInt(), tempAgora)
        return DicasClima.Entrada(chovendo,
            (i0 until fim).map { i -> DicasClima.Hora(hTempo[i].substring(11, 13).toInt(), if (i == i0) tempAgora.toDouble() else hTemp[i],
                hChuva[i], hUv.getOrElse(i) { 0.0 }, if (i == i0) eDia else eDiaNaHora(i), hTempo[i].startsWith(hoje)) },
            maxHoje, dChuva.getOrNull(1), fahrenheit = WeatherConfig.USAR_FAHRENHEIT)
    }
}

object Forecast {
    /** Teste de telas: uma previsão fixa no formato da Open-Meteo, para desenhar sem rede. */
    @Volatile var dadosDeTeste: JSONObject? = null

    /** A previsão da memória vale por 30 min (a do topo da HOME é renovada a cada 15). */
    const val CACHE_MS = 30 * 60_000L
    /** A previsão e quando a busca dela COMEÇOU (antes de ler o lugar), para comparar com a troca de cidade. */
    @Volatile private var guardada: Pair<Long, ForecastData>? = null

    /** A última previsão buscada, se tiver menos de [CACHE_MS] e for do lugar de agora (trocou a cidade = não serve mais). */
    fun recente(ctx: Context): ForecastData? = guardada?.takeIf {
        ClockAge.of(it.first) < CACHE_MS && !LocalClima.climaDeAntes(LocalClima.alteradoEm(ctx), it.first)
    }?.second

    /**
     * A última [load] parou por falta de lugar (nenhuma fonte disse onde a TV está), não por falta de rede. A tela de
     * previsão usa para pedir a cidade em vez de mandar conferir a internet (Revisão na Sala, build da Play nova, 03/12/2026).
     */
    @Volatile var semLugar = false
        private set

    /** Busca na rede (fora da thread da tela). null = sem lugar ([semLugar]) ou sem rede. */
    fun load(ctx: Context): ForecastData? {
        // O teste de telas tem índice do ar 42, a não ser que a previsão fixa traga o seu "air_quality" (vazio = sem ar,
        // como no MET Norway e nos modelos abertos).
        dadosDeTeste?.let { semLugar = false
            val ar = if (it.has("air_quality")) it.optJSONObject("air_quality")?.optInt("us_aqi", -1)?.takeIf { a -> a >= 0 } else 42
            return parse(it, Localizacao.Ponto(-23.55, -46.63, "teste", "Bairro de exemplo"), ar) }
        val inicio = System.currentTimeMillis()
        val ponto = Localizacao.atual(ctx) { Http.getText(it) }
        semLugar = ponto == null
        if (ponto == null) return null
        val unidade = if (WeatherConfig.USAR_FAHRENHEIT) "&temperature_unit=fahrenheit" else ""
        val openMeteo = WeatherSource.kind(ctx) == WeatherSource.Kind.OPEN_METEO
        val j = if (!openMeteo) WeatherSource.forecast(ctx, ponto.lat, ponto.lon, desdeAgora = false) ?: return null else JSONObject(Http.getText(
            "https://api.open-meteo.com/v1/forecast?latitude=${ponto.lat}&longitude=${ponto.lon}" +
                "&current=temperature_2m,apparent_temperature,relative_humidity_2m,weather_code,pressure_msl,wind_speed_10m,wind_direction_10m,is_day,cloud_cover" +
                "&hourly=temperature_2m,precipitation_probability,weather_code,wind_speed_10m,visibility,dew_point_2m,uv_index" +
                "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,sunrise,sunset,precipitation_sum" +
                "&timezone=auto&forecast_days=${FaixaDias.DIAS}$unidade"
        ) ?: return null)
        // Qualidade do ar: Open-Meteo (Ultra) ou WeatherAPI (Pro, já no JSON convertido); no MET (Básico) fica sem.
        val aqi = if (!openMeteo) j.optJSONObject("air_quality")?.optInt("us_aqi", -1)?.takeIf { it >= 0 } else try {
            JSONObject(Http.getText("https://air-quality-api.open-meteo.com/v1/air-quality?latitude=${ponto.lat}&longitude=${ponto.lon}&current=us_aqi")
                ?: "{}").optJSONObject("current")?.optInt("us_aqi", -1)?.takeIf { it >= 0 }
        } catch (e: Exception) { null }
        return parse(j, ponto, aqi).also { it.buscadaEm = System.currentTimeMillis(); guardada = inicio to it }
    }

    /** A guardada se for recente; senão busca. */
    fun recenteOuBusca(ctx: Context): ForecastData? = recente(ctx) ?: try { load(ctx) } catch (e: Exception) { null }

    /** O JSON no formato da Open-Meteo (o MET e a WeatherAPI já chegam convertidos nele) vira [ForecastData]. */
    fun parse(j: JSONObject, ponto: Localizacao.Ponto, aqi: Int?): ForecastData {
        val c = j.getJSONObject("current"); val h = j.getJSONObject("hourly"); val d = j.getJSONObject("daily")
        fun <T> lista(o: JSONObject, k: String, f: (org.json.JSONArray, Int) -> T) = o.getJSONArray(k).let { a -> (0 until a.length()).map { f(a, it) } }
        return ForecastData(
            ponto, c.getString("time"),
            c.getDouble("temperature_2m"), c.getDouble("apparent_temperature"), c.getInt("relative_humidity_2m"), c.getInt("weather_code"),
            c.getDouble("pressure_msl"), c.getDouble("wind_speed_10m"), c.getInt("wind_direction_10m"),
            // Mesma regra da HOME (Astronomia.eDia, com o crepúsculo): antes era o is_day cru da API e as telas discordavam.
            Astronomia.eDia(System.currentTimeMillis(), ponto.lat, ponto.lon, c.getInt("is_day") == 1),
            lista(h, "time") { a, i -> a.getString(i) }, lista(h, "temperature_2m") { a, i -> a.optDouble(i) },
            lista(h, "precipitation_probability") { a, i -> a.optInt(i, 0) }, lista(h, "weather_code") { a, i -> a.optInt(i, 3) },
            lista(h, "wind_speed_10m") { a, i -> a.optDouble(i) }, lista(h, "visibility") { a, i -> a.optDouble(i) },
            lista(h, "dew_point_2m") { a, i -> a.optDouble(i) }, lista(h, "uv_index") { a, i -> a.optDouble(i, 0.0) },
            lista(d, "time") { a, i -> a.getString(i) }, lista(d, "weather_code") { a, i -> a.optInt(i, 3) },
            lista(d, "temperature_2m_max") { a, i -> a.optDouble(i) }, lista(d, "temperature_2m_min") { a, i -> a.optDouble(i) },
            lista(d, "precipitation_probability_max") { a, i -> a.optInt(i, 0) },
            lista(d, "sunrise") { a, i -> a.getString(i) }, lista(d, "sunset") { a, i -> a.getString(i) },
            d.getJSONArray("precipitation_sum").optDouble(0, 0.0),
            aqi,
            j.optText("fonte"),
            c.optInt("cloud_cover", -1),
        )
    }

    /**
     * A medida "do topo" (aeroporto/estação que a HOME mostra), se tiver até 90 min: temperatura, chovendo, céu e
     * umidade. As telas usam estes no lugar do modelo para não discordar da HOME (teste na TV, 15/11/2026).
     */
    class Topo(val temp: Int?, val chovendo: Boolean, val codigo: Int?, val umidade: Int?)

    fun topo(ctx: Context): Topo {
        val g = SavedWeather.now(ctx)?.takeIf { ClockAge.of(it.em) < 90 * 60_000L } ?: return Topo(null, false, null, null)
        return Topo(g.temp, g.chovendo, g.codigo.takeIf { it >= 0 }, g.umidade.takeIf { it >= 0 })
    }

    /** "2026-11-02T16:15" -> minutos desde a meia-noite (só a hora do lugar; sem fuso, de propósito). */
    fun minutos(t: String) = t.substring(11, 13).toInt() * 60 + t.substring(14, 16).toInt()
}

/** Os textos da previsão no idioma da TV (a frase do dia, as dicas, UV e ar), iguais no Clima e no descanso. */
object ForecastText {
    fun hora(ctx: Context, h: Int) = ctx.getString(R.string.cl_hora, h)

    fun frase(ctx: Context, f: DicasClima.Frase): String = when (f.tipo) {
        DicasClima.TipoFrase.PARA_AS -> ctx.getString(R.string.cl_f_parar, hora(ctx, f.a))
        DicasClima.TipoFrase.CHUVA_SEGUE -> ctx.getString(R.string.cl_f_segue)
        DicasClima.TipoFrase.CHUVA_AGORA -> ctx.getString(R.string.cl_f_chuva_agora, RainChance.texto(ctx, f.b))
        DicasClima.TipoFrase.CHUVA_AS -> ctx.getString(R.string.cl_f_chuva, hora(ctx, f.a), RainChance.texto(ctx, f.b))
        DicasClima.TipoFrase.CALOR -> ctx.getString(R.string.cl_f_calor, f.a, hora(ctx, f.b))
        DicasClima.TipoFrase.FRIO -> ctx.getString(R.string.cl_f_frio, f.a)
        DicasClima.TipoFrase.SOL_FORTE -> ctx.getString(R.string.cl_f_sol, hora(ctx, f.a), hora(ctx, f.b))
        DicasClima.TipoFrase.TALVEZ -> ctx.getString(R.string.cl_f_talvez, RainChance.texto(ctx, f.a))
        DicasClima.TipoFrase.AMANHA_CHUVA -> ctx.getString(R.string.cl_f_amanha, RainChance.texto(ctx, f.a))
        DicasClima.TipoFrase.CALMO -> ctx.getString(R.string.cl_f_calmo, f.a)
    }

    fun dica(ctx: Context, d: DicasClima.Dica): String = when (d.resposta) {
        DicasClima.Resposta.AGORA -> ctx.getString(R.string.cl_v_agora)
        DicasClima.Resposta.SIM_AS -> ctx.getString(R.string.cl_v_sim_as, hora(ctx, d.hora))
        DicasClima.Resposta.TALVEZ -> ctx.getString(R.string.cl_v_talvez)
        DicasClima.Resposta.NAO -> ctx.getString(R.string.cl_v_nao)
        DicasClima.Resposta.ATE -> ctx.getString(R.string.cl_v_ate, hora(ctx, d.hora))
        DicasClima.Resposta.SECA_HOJE -> ctx.getString(R.string.cl_v_seca)
        DicasClima.Resposta.MELHOR_NAO -> ctx.getString(R.string.cl_v_melhor_nao)
        DicasClima.Resposta.AMANHA_SIM -> ctx.getString(R.string.cl_v_amanha_sim)
        DicasClima.Resposta.AMANHA_NAO -> ctx.getString(R.string.cl_v_amanha_nao)
        DicasClima.Resposta.AS -> ctx.getString(R.string.cl_v_as, hora(ctx, d.hora))
        DicasClima.Resposta.AMANHA_AS -> ctx.getString(R.string.cl_v_amanha_as, hora(ctx, d.hora))
        DicasClima.Resposta.HOJE_NAO -> ctx.getString(R.string.cl_v_hoje_nao)
    }

    fun uv(ctx: Context, uv: Double) = ctx.getString(when {
        uv < 3 -> R.string.uv_baixo; uv < 6 -> R.string.uv_moderado; uv < 8 -> R.string.uv_alto; uv < 11 -> R.string.uv_muito_alto; else -> R.string.uv_extremo
    })

    /**
     * O nome da 3ª tela da Previsão pelo que ela mostra de fato (caça 03/12/2026): o cartão do ar só existe com índice
     * (MET Norway e modelos abertos não mandam; a WeatherAPI só com a chave no servidor) e o da lua só com a chave
     * CARTAO_LUA. Antes a seta e o leitor de tela diziam "Detalhes, ar, sol e lua" numa tela sem o ar.
     */
    fun detailsPageTitle(hasAir: Boolean, hasMoon: Boolean): Int = when {
        hasAir && hasMoon -> R.string.cl_pg_detalhes
        hasAir -> R.string.cl_pg_detalhes_ar_sol
        hasMoon -> R.string.cl_pg_detalhes_sol_lua
        else -> R.string.cl_pg_detalhes_sol
    }

    /** UV que pede atenção (o fio fica laranja no descanso). */
    fun uvAlto(uv: Double) = uv >= 8

    fun aqi(ctx: Context, a: Int): Pair<String, Int> = when {
        a <= 50 -> ctx.getString(R.string.aq_boa) to 0xFF7BE0A0.toInt()
        a <= 100 -> ctx.getString(R.string.aq_moderada) to 0xFFF2E26B.toInt()
        a <= 150 -> ctx.getString(R.string.aq_sensiveis) to 0xFFFFB566.toInt()
        a <= 200 -> ctx.getString(R.string.aq_ruim) to 0xFFFF7A6B.toInt()
        a <= 300 -> ctx.getString(R.string.aq_muito_ruim) to 0xFFD08CFF.toInt()
        // Vermelho de alerta, não rosa (era #FF5C7A; Paulo detesta rosa, auditoria de cores 27/11/2026).
        else -> ctx.getString(R.string.aq_perigosa) to 0xFFF0443A.toInt()
    }

    /** "do nordeste" a partir dos graus de onde o vento vem (a rosa dos ventos das strings). */
    fun rosa(ctx: Context, graus: Int): String = ctx.resources.getStringArray(R.array.rosa_ventos)[((graus + 22.5) / 45).toInt() % 8]
}

/** Ponto de orvalho pela fórmula de Magnus (constantes de Sonntag, erro < 0,4 °C entre -45 e 60 °C). */
object Orvalho {
    fun de(temp: Double, umidade: Int, fahrenheit: Boolean = false): Double {
        val c = if (fahrenheit) (temp - 32) * 5 / 9 else temp
        val rh = umidade.coerceIn(1, 100) / 100.0
        val g = kotlin.math.ln(rh) + 17.62 * c / (243.12 + c)
        val d = 243.12 * g / (17.62 - g)
        return if (fahrenheit) d * 9 / 5 + 32 else d
    }
}
