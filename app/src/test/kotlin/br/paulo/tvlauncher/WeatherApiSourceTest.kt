package br.paulo.tvlauncher

import br.paulo.tvlauncher.weather.WeatherApiJson
import br.paulo.tvlauncher.weather.WeatherApiSource
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

/**
 * WeatherApiSource (plano Pro, 19/11/2026): a resposta da WeatherAPI (pelo api.sofaly.tv) vira o formato da Open-Meteo.
 * A amostra é montada com os campos da documentação (weatherapi.com/docs/forecast-api); não é uma resposta real.
 * weatherapi-brasilia.json (02/12/2026) é uma resposta completa no formato real (3 dias x 24 h, aqi=yes, com nulls
 * explícitos), montada com os nomes de campo oficiais para Brasília; os ouros são a saída do conversor antigo (JSONObject),
 * gravada rodando uma cópia dele (do commit anterior à troca) só para isso: weatherapi-brasilia-ouro-{agora,meianoite,amanha}-c,
 * -agora-f e, para as respostas tortas de [casos], weatherapi-brasilia-ouro-casos.json (null = o antigo recusava;
 * "=caso" = a mesma saída daquele caso; "amanha-c" = a do ouro de amanhã).
 */
class WeatherApiSourceTest {
    // 19/11/2026 14:30 em São Paulo (17:30 UTC).
    private val agora = 1795109400000L

    private fun hora(data: String, h: Int, temp: Double, chance: Int, codigo: Int) = JSONObject()
        .put("time", "%s %02d:00".format(data, h)).put("temp_c", temp).put("temp_f", temp * 9 / 5 + 32)
        .put("condition", JSONObject().put("code", codigo)).put("chance_of_rain", chance).put("wind_kph", 10.0)
        .put("vis_km", 10.0).put("dewpoint_c", 15.0).put("dewpoint_f", 59.0).put("uv", 5.0)

    private fun dia(data: String, max: Double, min: Double, chance: Int, codigo: Int) = JSONObject()
        .put("date", data)
        .put("day", JSONObject().put("maxtemp_c", max).put("mintemp_c", min).put("maxtemp_f", max * 9 / 5 + 32).put("mintemp_f", min * 9 / 5 + 32)
            .put("daily_chance_of_rain", chance).put("totalprecip_mm", 3.2).put("condition", JSONObject().put("code", codigo)))
        .put("hour", JSONArray().apply { for (h in 0..23) put(hora(data, h, 20.0 + h / 2.0, if (h >= 16) 80 else 10, if (h >= 16) 1243 else 1003)) })

    private val amostra = JSONObject()
        .put("location", JSONObject().put("tz_id", "America/Sao_Paulo"))
        .put("current", JSONObject().put("temp_c", 27.0).put("temp_f", 80.6).put("feelslike_c", 29.0).put("feelslike_f", 84.2)
            .put("humidity", 60).put("condition", JSONObject().put("code", 1003)).put("precip_mm", 0.0).put("pressure_mb", 1012.0)
            .put("wind_kph", 12.0).put("wind_degree", 90).put("is_day", 1)
            .put("air_quality", JSONObject().put("pm2_5", 12.0).put("pm10", 20.0)))
        .put("forecast", JSONObject().put("forecastday", JSONArray()
            .put(dia("2026-11-18", 30.0, 18.0, 0, 1000))   // ontem: fica de fora
            .put(dia("2026-11-19", 31.0, 19.0, 85, 1243))
            .put(dia("2026-11-20", 28.0, 18.0, 40, 1063))
            .put(dia("2026-11-21", 26.0, 17.0, 10, 1006))))

    /** Texto -> modelo tipado (refatoração G, 02/12/2026), como faz o [WeatherApiSource.previsao]. */
    private fun tipar(j: JSONObject) = WeatherApiJson.parse(j.toString())!!

    private fun converter(desdeAgora: Boolean = true, dias: Int = 9, f: Boolean = false) =
        WeatherApiSource.converter(tipar(amostra), agora, -23.55, -46.63, dias, desdeAgora, f)

    // ---------------------------------------------------------------- resposta completa (Brasília) e ouros

    private fun bruto() = JSONObject(javaClass.getResource("/clima/weatherapi-brasilia.json")!!.readText())
    private val agoraBsb = 1796236200000L   // 02/12/2026 15:30 em Brasília (18:30 UTC)
    /** 03/12/2026 15:30 em Brasília: o primeiro dia da resposta (02/12) fica para trás e é pulado. */
    private val amanhaBsb = agoraBsb + 86_400_000L

    private fun converterBsb(j: JSONObject, desdeAgora: Boolean = true, dias: Int = 9, f: Boolean = false) =
        WeatherApiSource.converter(tipar(j), agoraBsb, -15.79, -47.88, dias, desdeAgora, f)

    /**
     * JSON tipado (refatoração G, 02/12/2026): a saída do conversor é IGUAL à do conversor antigo (JSONObject), gravada em
     * weatherapi-brasilia-ouro-*.json antes da troca (com o org.json do Android: ordem de inserção). Mudou o formato de
     * propósito? Regrave os arquivos e diga no PR por quê.
     */
    @Test fun mesmaSaidaDoConversorAntigo() {
        val texto = javaClass.getResource("/clima/weatherapi-brasilia.json")!!.readText()
        // nome -> (relógio, desde agora, Fahrenheit, dias). "amanha-c": um dia depois, o primeiro dia da resposta é pulado.
        val ouros = mapOf("agora-c" to listOf(agoraBsb, true, false, 9), "meianoite-c" to listOf(agoraBsb, false, false, 9),
            "agora-f" to listOf(agoraBsb, true, true, 2), "amanha-c" to listOf(amanhaBsb, true, false, 9))
        for ((nome, a) in ouros) {
            val ouro = javaClass.getResource("/clima/weatherapi-brasilia-ouro-$nome.json")!!.readText()
            val novo = WeatherApiSource.converter(WeatherApiJson.parse(texto)!!, a[0] as Long, -15.79, -47.88, a[3] as Int, a[1] as Boolean, a[2] as Boolean)
            assertEquals("saída mudou: $nome", canon(JSONObject(ouro)), canon(novo))
            assertEquals("texto mudou: $nome", ouro.trimEnd(), novo.toString(1))
        }
    }

    // ---------------------------------------------------------------- mesma saída do antigo em respostas tortas

    /**
     * Um caso: a resposta de Brasília com [mexer] aplicado, convertida em Celsius desde agora. [mexerAntigo] (diferenças de
     * propósito) é a entrada em que o conversor antigo dá a saída que o novo deve dar; null = a mesma de [mexer].
     */
    private class Caso(val agora: Long, val dias: Int, val mexer: (JSONObject) -> Unit, val mexerAntigo: ((JSONObject) -> Unit)? = null)

    private fun JSONObject.dias() = getJSONObject("forecast").getJSONArray("forecastday")
    private fun JSONObject.dia(i: Int) = dias().getJSONObject(i)
    private fun JSONObject.hora(d: Int, h: Int) = dia(d).getJSONArray("hour").getJSONObject(h)
    private fun JSONObject.cur() = getJSONObject("current")

    /** Valores do tipo errado para um campo que devia ser objeto / lista (nome -> valor). */
    private val naoObjeto = mapOf("texto" to "x", "numero" to 7, "lista" to JSONArray().put(1))
    private val naoLista = mapOf("texto" to "x", "numero" to 7, "objeto" to JSONObject().put("a", 1))
    private val naoItem = mapOf("texto" to "x", "numero" to 7, "lista" to JSONArray(), "null" to JSONObject.NULL)

    /**
     * Campos sem os opcionais (feelslike, pressão, umidade, vento, is_day, condition, tz_id, chance e condition de um dia):
     * cada padrão do novo tem de ser o do optDouble/optInt/optJSONObject de antes.
     */
    private val semOpcionais: (JSONObject) -> Unit = { j ->
        for (k in listOf("feelslike_c", "feelslike_f", "pressure_mb", "humidity", "wind_degree", "is_day", "condition")) j.cur().remove(k)
        j.getJSONObject("location").remove("tz_id")
        j.dia(1).getJSONObject("day").apply { remove("daily_chance_of_rain"); remove("condition") }
    }

    private val casos: Map<String, Caso> = buildMap {
        put("padroes", Caso(agoraBsb, 9, semOpcionais))
        // Objetos do tipo errado: o antigo usava optJSONObject (ignora) ou getJSONObject (lança): o novo faz o mesmo.
        for ((tipo, v) in naoObjeto) {
            put("location-$tipo", Caso(agoraBsb, 9, { it.put("location", v) }))
            put("current-$tipo", Caso(agoraBsb, 9, { it.put("current", v) }))
            put("air_quality-$tipo", Caso(agoraBsb, 9, { it.cur().put("air_quality", v) }))
            put("current.condition-$tipo", Caso(agoraBsb, 9, { it.cur().put("condition", v) }))
            put("forecast-$tipo", Caso(agoraBsb, 9, { it.put("forecast", v) }))
            put("day-usado-$tipo", Caso(agoraBsb, 9, { it.dia(1).put("day", v) }))
            put("day-pulado-$tipo", Caso(amanhaBsb, 9, { it.dia(0).put("day", v) }))
            put("day.condition-$tipo", Caso(agoraBsb, 9, { it.dia(1).getJSONObject("day").put("condition", v) }))
            put("hour.condition-$tipo", Caso(agoraBsb, 9, { it.hora(1, 20).put("condition", v) }))
            put("code-$tipo", Caso(agoraBsb, 9, { it.hora(1, 21).getJSONObject("condition").put("code", v) }))
        }
        // Listas do tipo errado.
        for ((tipo, v) in naoLista) {
            put("forecastday-$tipo", Caso(agoraBsb, 9, { it.getJSONObject("forecast").put("forecastday", v) }))
            put("hour-usado-$tipo", Caso(agoraBsb, 9, { it.dia(1).put("hour", v) }))
            put("hour-pulado-$tipo", Caso(amanhaBsb, 9, { it.dia(0).put("hour", v) }))
        }
        // Itens da lista que não são objeto: em forecastday o antigo lançava sempre (getJSONObject(i) antes do filtro),
        // nas horas só nos dias usados.
        for ((tipo, v) in naoItem) {
            put("forecastday-item-pulado-$tipo", Caso(amanhaBsb, 9, { it.dias().put(0, v) }))
            put("forecastday-item-alem-$tipo", Caso(agoraBsb, 2, { it.dias().put(2, v) }))
            put("hour-item-usado-$tipo", Caso(agoraBsb, 9, { it.dia(1).getJSONArray("hour").put(5, v) }))
            put("hour-item-pulado-$tipo", Caso(amanhaBsb, 9, { it.dia(0).getJSONArray("hour").put(5, v) }))
        }
        // Texto do tipo errado (optString).
        put("date-alem-objeto", Caso(agoraBsb, 2, { it.dia(2).put("date", JSONObject().put("a", 1)) }))
        put("date-alem-lista", Caso(agoraBsb, 2, { it.dia(2).put("date", JSONArray().put(1)) }))
        put("date-usado-numero", Caso(agoraBsb, 9, { it.dia(1).put("date", 7) }))
        put("time-numero", Caso(agoraBsb, 9, { it.hora(1, 3).put("time", 5) }))
        put("time-objeto", Caso(agoraBsb, 9, { it.hora(1, 4).put("time", JSONObject()) }))
        put("time-null", Caso(agoraBsb, 9, { it.hora(1, 6).put("time", JSONObject.NULL) }))
        put("tz_id-numero", Caso(agoraBsb, 9, { it.getJSONObject("location").put("tz_id", 7) }))
        put("tz_id-objeto", Caso(agoraBsb, 9, { it.getJSONObject("location").put("tz_id", JSONObject().put("a", 1)) }))
        // Diferenças de propósito (ver o KDoc do converter): o novo dá o que o antigo dava SEM aquele campo.
        put("tz_id-null", Caso(agoraBsb, 9, { it.getJSONObject("location").put("tz_id", JSONObject.NULL) },
            { it.getJSONObject("location").remove("tz_id") }))
        put("date-usado-null", Caso(agoraBsb, 9, { it.dia(1).put("date", JSONObject.NULL) }, { it.dia(1).remove("date") }))
        put("pressure-NaN", Caso(agoraBsb, 9, { it.cur().put("pressure_mb", "NaN") }, { it.cur().remove("pressure_mb") }))
        put("feelslike-Infinity", Caso(agoraBsb, 9, { it.cur().put("feelslike_c", "Infinity") }, { it.cur().remove("feelslike_c") }))
        put("humidity-Infinity", Caso(agoraBsb, 9, { it.cur().put("humidity", "Infinity") }, { it.cur().remove("humidity") }))
        // Campo Int com "NaN": o optInt já dava 0 (= o padrão), então aqui não muda nada.
        put("chance-NaN", Caso(agoraBsb, 9, { it.hora(1, 2).put("chance_of_rain", "NaN") }))
    }

    /** Como o [WeatherApiSource.previsao]: qualquer falha na leitura ou na conversão = null (fica a outra fonte). */
    private fun novo(texto: String, c: Caso): JSONObject? {
        val wa = WeatherApiJson.parse(texto) ?: return null
        return try { WeatherApiSource.converter(wa, c.agora, -15.79, -47.88, c.dias, true, false) } catch (e: Exception) { null }
    }

    /** Fuso do aparelho fixo (Tóquio, longe de Brasília) para o caso sem tz_id dar a mesma saída em qualquer máquina. */
    private fun <T> comFusoDoAparelho(bloco: () -> T): T {
        val antes = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Tokyo"))
        try { return bloco() } finally { TimeZone.setDefault(antes) }
    }

    private val esperados by lazy { JSONObject(javaClass.getResource("/clima/weatherapi-brasilia-ouro-casos.json")!!.readText()) }

    /** Confere o caso contra a saída do conversor antigo, gravada em weatherapi-brasilia-ouro-casos.json. */
    private fun conferir(nome: String) = comFusoDoAparelho {
        val c = casos.getValue(nome)
        val saida = novo(bruto().also(c.mexer).toString(), c)
        var ouro = esperados.get(nome)
        // "=outro": a mesma saída do caso "outro"; "amanha-c": a do ouro weatherapi-brasilia-ouro-amanha-c.json.
        if (ouro is String && ouro.startsWith("=")) ouro = esperados.get(ouro.drop(1))
        if (ouro is String) ouro = JSONObject(javaClass.getResource("/clima/weatherapi-brasilia-ouro-$ouro.json")!!.readText())
        if (ouro == JSONObject.NULL) assertNull("$nome: o antigo recusava", saida)
        else {
            assertNotNull("$nome: o antigo convertia", saida)
            assertEquals("saída mudou: $nome", canon(ouro), canon(saida))
            assertEquals("texto mudou: $nome", ouro.toString(), saida.toString())
            semNaN(saida)
        }
    }

    /** (a) Sem os campos opcionais: os padrões do novo são os do antigo. */
    @Test fun semCamposOpcionaisMesmaSaidaDoAntigo() = conferir("padroes")

    /** (b) Objeto/lista/texto do tipo errado: o novo ignora, pula ou recusa exatamente onde o antigo fazia isso. */
    @Test fun tipoErradoMesmaSaidaDoAntigo() {
        assertEquals("um esperado por caso", casos.keys, esperados.keys().asSequence().toSet())
        for (nome in casos.keys) if (nome != "padroes") conferir(nome)
    }

    /** Diferença de propósito: JSON fora da norma (comentário, texto depois) o org.json aceitava; o novo recusa. */
    @Test fun jsonForaDaNormaRecusado() {
        val texto = javaClass.getResource("/clima/weatherapi-brasilia.json")!!.readText()
        assertNull(WeatherApiJson.parse("// x\n$texto"))
        assertNull(WeatherApiJson.parse("$texto fim"))
        assertNotNull(WeatherApiJson.parse(texto))
    }

    /** O JSON com as chaves em ordem alfabética, em todos os níveis (comparação que não depende da ordem; igual ao ClimaMetTest). */
    private fun canon(v: Any?): String = when (v) {
        is JSONObject -> v.keys().asSequence().sorted().joinToString(",", "{", "}") { "${JSONObject.quote(it)}:${canon(v.get(it))}" }
        is JSONArray -> (0 until v.length()).joinToString(",", "[", "]") { canon(v.get(it)) }
        is String -> JSONObject.quote(v)
        is Number -> JSONObject.numberToString(v)   // 26.0 e 26 escrevem igual, como no arquivo
        else -> v.toString()
    }

    /** Nenhum NaN/infinito em lugar nenhum da saída (o Android nem deixaria pôr; isto confere o que saiu). */
    private fun semNaN(v: Any?, onde: String = "") {
        when (v) {
            is JSONObject -> v.keys().forEach { semNaN(v.get(it), "$onde.$it") }
            is JSONArray -> for (i in 0 until v.length()) semNaN(v.get(i), "$onde[$i]")
            is Double -> assertTrue("NaN/infinito em $onde", v.isFinite())
            is Float -> assertTrue("NaN/infinito em $onde", v.isFinite())
        }
    }

    /** Caça 02/12/2026 (a mesma do MET): hora sem temp_c, ou com temp_c null, não derruba a previsão nem vira NaN. */
    @Test fun horaSemTemperaturaNaoDerrubaAPrevisao() {
        val j = bruto()
        val horas = j.getJSONObject("forecast").getJSONArray("forecastday").getJSONObject(0).getJSONArray("hour")
        for (i in 3..6) horas.getJSONObject(i).remove("temp_c")
        for (i in 7..8) horas.getJSONObject(i).put("temp_c", JSONObject.NULL)
        val saida = converterBsb(j, desdeAgora = false)
        val h = saida.getJSONObject("hourly").getJSONArray("temperature_2m")
        assertEquals(72, h.length())
        for (k in 0 until h.length()) {
            if (k in 3..8) assertTrue("hora $k devia ser null", h.isNull(k))
            else assertTrue("hora $k sem temperatura", !h.isNull(k) && !h.getDouble(k).isNaN())
        }
        semNaN(saida)
        // Em Fahrenheit as mesmas horas têm temp_f: saem com número.
        val f = converterBsb(j, desdeAgora = false, f = true).getJSONObject("hourly").getJSONArray("temperature_2m")
        for (k in 3..8) assertFalse("hora $k em F", f.isNull(k))
    }

    /** pm2_5 null (a API às vezes manda): como o optDouble de antes (NaN -> ignorado), o índice sai só do pm10. */
    @Test fun pm25NuloUsaSoOPm10() {
        val j = bruto().apply { getJSONObject("current").getJSONObject("air_quality").put("pm2_5", JSONObject.NULL) }
        assertEquals(10, converterBsb(j).getJSONObject("air_quality").getInt("us_aqi"))   // pm10 11.1 -> 10 (era 41 pelo pm2_5 7.4)
        j.getJSONObject("current").getJSONObject("air_quality").put("pm10", JSONObject.NULL)
        assertFalse(converterBsb(j).has("air_quality"))   // nenhum dos dois: o cartão do ar some, como antes
    }

    /**
     * Número estranho vira o padrão daquele campo, como o optDouble/optInt de antes: número entre aspas vale o número,
     * texto que não é número vale o padrão. Diferença de propósito: "NaN" (texto) antes virava NaN e o put lançava
     * (previsão inteira caía); agora é o padrão.
     */
    @Test fun numeroEstranhoViraOPadrao() {
        val j = bruto()
        val h0 = j.getJSONObject("forecast").getJSONArray("forecastday").getJSONObject(0).getJSONArray("hour").getJSONObject(0)
        h0.put("uv", "5.5").put("wind_kph", "n/a").put("vis_km", "NaN").put("chance_of_rain", 85.7)
            .put("condition", JSONObject().put("code", "1243"))
        val h = converterBsb(j, desdeAgora = false).getJSONObject("hourly")
        assertEquals(5.5, h.getJSONArray("uv_index").getDouble(0), 0.0)
        assertEquals(0.0, h.getJSONArray("wind_speed_10m").getDouble(0), 0.0)
        assertEquals(10000.0, h.getJSONArray("visibility").getDouble(0), 0.0)
        assertEquals(85, h.getJSONArray("precipitation_probability").getInt(0))   // optInt truncava
        assertEquals(81, h.getJSONArray("weather_code").getInt(0))
    }

    /** O que o antigo recusava (e a TV ficava com a outra fonte) continua recusado: texto quebrado, sem current, sem dias. */
    @Test fun respostaQuebradaContinuaRecusada() {
        assertNull(WeatherApiJson.parse("<html>502</html>"))
        assertNull(WeatherApiJson.parse("[1,2]"))
        // current do tipo errado: a leitura passa (nenhum campo derruba a leitura) e a conversão recusa, como o getJSONObject.
        val torto = WeatherApiJson.parse("{\"current\": 3}")
        assertNotNull(torto)
        assertTrue(runCatching { WeatherApiSource.converter(torto!!, agoraBsb, -15.79, -47.88, 9, true, false) }.isFailure)
        for (sem in listOf("current", "forecast")) {
            val j = bruto().apply { remove(sem) }
            val wa = WeatherApiJson.parse(j.toString())
            assertNotNull(wa)
            assertTrue("sem $sem devia lançar", runCatching { WeatherApiSource.converter(wa!!, agoraBsb, -15.79, -47.88, 9, true, false) }.isFailure)
        }
        val semMax = bruto().apply {
            getJSONObject("forecast").getJSONArray("forecastday").getJSONObject(1).getJSONObject("day").remove("maxtemp_c")
        }
        assertTrue(runCatching { converterBsb(semMax) }.isFailure)
        // Em Fahrenheit a máxima é outra chave: aquele dia segue inteiro.
        assertEquals(3, WeatherApiSource.dias(converterBsb(semMax, f = true)))
    }

    @Test fun codigosViramWmo() {
        assertEquals(0, WeatherApiSource.codigoWmo(1000))
        assertEquals(2, WeatherApiSource.codigoWmo(1003))
        assertEquals(3, WeatherApiSource.codigoWmo(1009))
        assertEquals(45, WeatherApiSource.codigoWmo(1135))
        assertEquals(45, WeatherApiSource.codigoWmo(1030))
        assertEquals(61, WeatherApiSource.codigoWmo(1183))
        assertEquals(81, WeatherApiSource.codigoWmo(1243))
        assertEquals(95, WeatherApiSource.codigoWmo(1276))
        assertEquals(75, WeatherApiSource.codigoWmo(1225))
        assertEquals(3, WeatherApiSource.codigoWmo(9999))
    }

    @Test fun aqiPelaReguaDaEpa() {
        assertEquals(50, WeatherApiSource.aqiAmericano(9.0, null))
        assertEquals(51, WeatherApiSource.aqiAmericano(9.1, null))
        assertEquals(100, WeatherApiSource.aqiAmericano(35.4, null))
        assertEquals(50, WeatherApiSource.aqiAmericano(null, 54.0))
        assertEquals(500, WeatherApiSource.aqiAmericano(900.0, null))
        assertEquals(56, WeatherApiSource.aqiAmericano(12.0, 20.0))   // o pior dos dois
        assertNull(WeatherApiSource.aqiAmericano(null, null))
    }

    @Test fun formatoDaOpenMeteo() {
        val j = converter()
        val c = j.getJSONObject("current")
        assertEquals("2026-11-19T14:00", c.getString("time"))
        assertEquals(27.0, c.getDouble("temperature_2m"), 0.01)
        assertEquals(29.0, c.getDouble("apparent_temperature"), 0.01)
        assertEquals(2, c.getInt("weather_code"))
        assertEquals(56, j.getJSONObject("air_quality").getInt("us_aqi"))
        assertEquals("weatherapi.com", j.getString("fonte"))

        val d = j.getJSONObject("daily")
        assertEquals("2026-11-19", d.getJSONArray("time").getString(0))   // ontem ficou de fora
        assertEquals(3, d.getJSONArray("time").length())
        assertEquals(85, d.getJSONArray("precipitation_probability_max").getInt(0))
        assertEquals(81, d.getJSONArray("weather_code").getInt(0))
        assertTrue(d.getJSONArray("sunrise").getString(0).startsWith("2026-11-19T05:"))

        val h = j.getJSONObject("hourly")
        assertEquals("2026-11-19T14:00", h.getJSONArray("time").getString(0))   // desde a hora cheia de agora
        assertEquals(10 + 24 * 2, h.getJSONArray("time").length())
        assertEquals(80, h.getJSONArray("precipitation_probability").getInt(2))   // 16 h: a chance de verdade
        assertEquals(10000.0, h.getJSONArray("visibility").getDouble(0), 0.1)
    }

    @Test fun desdeMeiaNoiteECorteDeDias() {
        val j = converter(desdeAgora = false, dias = 2)
        assertEquals("2026-11-19T00:00", j.getJSONObject("hourly").getJSONArray("time").getString(0))
        assertEquals(48, j.getJSONObject("hourly").getJSONArray("time").length())
        assertEquals(2, j.getJSONObject("daily").getJSONArray("time").length())
    }

    @Test fun fahrenheitESemAr() {
        val sem = JSONObject(amostra.toString()).apply { getJSONObject("current").remove("air_quality") }
        val j = WeatherApiSource.converter(tipar(sem), agora, -23.55, -46.63, 9, true, true)
        assertEquals(80.6, j.getJSONObject("current").getDouble("temperature_2m"), 0.01)
        assertFalse(j.has("air_quality"))
    }

    @Test fun pausaLongaSoSemChave() {
        assertEquals(6 * 3_600_000L, br.paulo.tvlauncher.weather.SofalyWeatherCall.pausaPara(503))
        for (c in listOf(400, 429, 500, 502)) assertEquals(15 * 60_000L, br.paulo.tvlauncher.weather.SofalyWeatherCall.pausaPara(c))
    }

    private fun previsao(dias: List<String>, horas: List<String>, fonte: String) = JSONObject()
        .put("daily", JSONObject().put("time", JSONArray(dias)).put("temperature_2m_max", JSONArray(dias.map { fonte })))
        .put("hourly", JSONObject().put("time", JSONArray(horas)).put("temperature_2m", JSONArray(horas.map { fonte })))
        .put("fonte", fonte)

    @Test fun completarComMetSoDepoisDoUltimoDia() {
        val wa = previsao(listOf("2026-11-19", "2026-11-20", "2026-11-21"), listOf("2026-11-21T23:00"), "wa")
        val met = previsao((19..27).map { "2026-11-$it" }, listOf("2026-11-21T23:00", "2026-11-22T00:00", "2026-11-22T06:00"), "met")
        val j = WeatherApiSource.completar(wa, met)
        assertEquals(9, WeatherApiSource.dias(j))
        val max = j.getJSONObject("daily").getJSONArray("temperature_2m_max")
        assertEquals("wa", max.getString(2)); assertEquals("met", max.getString(3))
        val horas = j.getJSONObject("hourly").getJSONArray("time")
        assertEquals(listOf("2026-11-21T23:00", "2026-11-22T00:00", "2026-11-22T06:00"), (0 until horas.length()).map { horas.getString(it) })
        assertEquals("wa", j.getString("fonte"))   // o crédito continua sendo da WeatherAPI
    }

    @Test fun completarSemMetOuFormatoDiferenteNaoMexe() {
        val wa = previsao(listOf("2026-11-19"), listOf(), "wa")
        assertEquals(1, WeatherApiSource.dias(WeatherApiSource.completar(wa, null)))
        val torto = previsao(listOf("2026-11-19", "2026-11-20"), listOf(), "met")
        torto.getJSONObject("daily").put("temperature_2m_max", JSONArray())
        assertEquals(1, WeatherApiSource.dias(WeatherApiSource.completar(wa, torto)))
    }
}
