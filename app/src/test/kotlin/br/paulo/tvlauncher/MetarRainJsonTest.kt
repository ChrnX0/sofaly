package br.paulo.tvlauncher

import br.paulo.tvlauncher.alarm.FaixaDias
import br.paulo.tvlauncher.weather.Localizacao
import br.paulo.tvlauncher.weather.Metar
import br.paulo.tvlauncher.weather.MetarJson
import br.paulo.tvlauncher.weather.MetarReading
import br.paulo.tvlauncher.weather.MultiModelRain
import br.paulo.tvlauncher.weather.WeatherSource
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Leitura tipada do METAR (MetarJson) e da chance de chuva multi-modelo da Open-Meteo (MultiModelRain), refatoração G
 * 02/12/2026: a mesma saída do leitor antigo (JSONObject, copiado aqui como [Antigo]) nas respostas gravadas de
 * resources/clima (10 aeroportos públicos; modelos para um ponto de Nova York) e nelas com cada campo usado trocado por um
 * tipo errado, apagado ou null. Diferença de propósito, testada à parte: null no eixo de horas vira "" (antes "null").
 */
class MetarRainJsonTest {
    private fun recurso(n: String) = javaClass.getResource("/clima/$n")!!.readText()
    private val modelos = listOf("ecmwf_ifs025", "icon_global", "gfs_seamless")

    /** O leitor de antes (ClimaFontes.medidaAeroporto e chuvaMediana até 02/12/2026), sem a rede e o log. */
    private object Antigo {
        fun metar(texto: String, lat: Double, lon: Double, agoraS: Long, fahrenheit: Boolean): MetarReading? = try {
            val lista = JSONArray(texto)
            val boletim = (0 until lista.length()).mapNotNull { lista.optJSONObject(it) }
                .filter { it.has("temp") && (agoraS - it.optLong("obsTime")) / 60 <= 90 }
                .minByOrNull { Localizacao.km(lat, lon, it.optDouble("lat"), it.optDouble("lon")) }
            if (boletim == null) null else {
                val km = Localizacao.km(lat, lon, boletim.optDouble("lat"), boletim.optDouble("lon"))
                val celsius = boletim.getDouble("temp")
                val umidade = if (boletim.has("dewp")) {
                    val orvalho = boletim.getDouble("dewp")
                    val vapor = { t: Double -> Math.exp(17.625 * t / (243.04 + t)) }
                    Math.round(100 * vapor(orvalho) / vapor(celsius)).toInt().coerceIn(0, 100)
                } else null
                val temp = Math.round(if (fahrenheit) celsius * 9 / 5 + 32 else celsius).toInt()
                val fenomeno = Metar.fenomeno(boletim.optString("wxString", ""))
                val camadas = boletim.optJSONArray("clouds")
                var nuvens = 1
                if (camadas != null) for (i in 0 until camadas.length()) {
                    nuvens = maxOf(nuvens, when (camadas.optJSONObject(i)?.optString("cover")) {
                        "SCT" -> 2
                        "BKN", "OVC" -> 3
                        else -> 1
                    })
                }
                MetarReading(temp, umidade, fenomeno, nuvens, km)
            }
        } catch (e: Exception) { null }

        fun chuva(texto: String, modelos: List<String>): Triple<List<String>, List<Int>, List<Int>?>? = try {
            val json = JSONObject(texto)
            val h = json.getJSONObject("hourly")
            val tempo = h.getJSONArray("time")
            val arrays = modelos.mapNotNull { h.optJSONArray("precipitation_probability_$it") }
            if (arrays.isEmpty()) throw IllegalStateException("sem modelos")
            val datas = (0 until tempo.length()).map { tempo.getString(it) }
            fun valores(a: JSONArray, n: Int) = (0 until n).map { i -> if (i < a.length() && !a.isNull(i)) a.optInt(i, -1).takeIf { it >= 0 } else null }
            val porModelo = arrays.map { valores(it, tempo.length()) }
            val d = json.optJSONObject("daily")
            fun porDia(campo: String) = d?.let { dj -> modelos.mapNotNull { dj.optJSONArray("${campo}_$it") }.map { valores(it, it.length()) } }
                ?.takeIf { it.isNotEmpty() }?.let { WeatherSource.mediana(it) }
            Triple(datas, WeatherSource.mediana(porModelo),
                FaixaDias.chanceDoDia(porDia("precipitation_probability_max"), porDia("precipitation_probability_mean")))
        } catch (e: Exception) { null }
    }

    private fun novaChuva(texto: String, m: List<String> = modelos) = MultiModelRain.ler(texto, m)?.let { Triple(it.horas, it.chuva, it.chuvaDias) }

    // Pontos perto de cada aeroporto da gravação (e um longe de todos), e o relógio: 10 min depois do boletim mais novo.
    private val pontos = listOf(51.47 to -0.45, 41.98 to -87.90, 47.45 to -122.31, 35.55 to 139.78, 0.0 to 0.0, Double.NaN to 0.0)
    private val agoras = listOf(1_796_222_400L, 1_796_221_800L + 91 * 60, 1_796_219_460L + 89 * 60)

    private fun mesmaSaidaMetar(caso: String, json: String) {
        for ((lat, lon) in pontos) for (agora in agoras) for (f in listOf(false, true)) {
            val antes = Antigo.metar(json, lat, lon, agora, f)
            val agoraNovo = MetarJson.ler(json, lat, lon, agora, f)
            // km NaN != NaN em data class: compara campo a campo.
            assertEquals("$caso $lat,$lon $agora $f", antes?.copy(km = 0.0), agoraNovo?.copy(km = 0.0))
            assertEquals("$caso km", antes?.km?.toString(), agoraNovo?.km?.toString())
        }
    }

    private fun mesmaSaidaChuva(caso: String, json: String) {
        for (m in listOf(modelos, modelos.take(1), listOf("nenhum"))) assertEquals("$caso $m", Antigo.chuva(json, m), novaChuva(json, m))
    }

    @Test fun respostasGravadas() {
        val metar = recurso("metar-estacoes.json")
        val londres = MetarJson.ler(metar, 51.47, -0.45, 1_796_222_400L, false)!!
        assertEquals(MetarReading(13, 100, 61, 3, londres.km), londres)    // EGLL: 13/13, -RA, OVC
        assertTrue(londres.km < 5)
        val chicago = MetarJson.ler(metar, 41.98, -87.90, 1_796_222_400L, true)!!
        assertEquals(35, chicago.temp); assertEquals(45, chicago.fenomeno); assertEquals(3, chicago.nuvens)   // 1,7 °C, BR, BKN
        assertNull(MetarJson.ler(metar, 51.47, -0.45, 1_796_221_800L + 91 * 60, false))   // tudo velho
        mesmaSaidaMetar("metar", metar)
        val chuva = recurso("openmeteo-modelos.json")
        val r = MultiModelRain.ler(chuva, modelos)!!
        assertEquals(24, r.horas.size); assertEquals(24, r.chuva.size)
        assertEquals(FaixaDias.DIAS, r.chuvaDias!!.size)
        mesmaSaidaChuva("chuva", chuva)
    }

    /** Valores do tipo errado; "sumir" apaga o campo. */
    private val tortos: List<Any> = listOf("", "  ", "x", "12", "0", "-3", "2.9", " 77 ", "12.7", "true", "FALSE", "-RA", "TSRA VCSH", "SCT",
        "BKN", "null", 7, 0, -1, 2.9, 1e3, 1_796_222_000L, true, false, JSONObject().put("cover", "OVC"), JSONArray().put(1).put("b"),
        JSONArray().put(JSONObject().put("cover", "BKN")), JSONArray(), JSONObject(), "sumir")

    /** Campos de texto em que null é a diferença de propósito (fora da troca por null). */
    private val textos = setOf("time")

    private fun trocar(raiz: Any, caminho: List<String>, v: Any) {
        val passo = caminho.first(); val resto = caminho.drop(1)
        when (raiz) {
            is JSONObject -> {
                if (passo == "*") { for (k in raiz.keys().asSequence().toList()) trocar(raiz, listOf(k) + resto, v); return }
                if (resto.isEmpty()) { if (v == "sumir") raiz.remove(passo) else raiz.put(passo, v); return }
                raiz.opt(passo)?.let { trocar(it, resto, v) }
            }
            is JSONArray -> {
                val idx = if (passo == "*") (0 until raiz.length()).toList() else listOf(passo.toInt())
                for (i in idx) {
                    if (i >= raiz.length()) continue
                    if (resto.isEmpty()) { if (v == "sumir") raiz.put(i, JSONObject.NULL) else raiz.put(i, v) } else trocar(raiz.get(i), resto, v)
                }
            }
        }
    }

    private fun partes(c: String) = c.replace("[", ".").replace("]", "").split('.').filter { it.isNotEmpty() }

    private fun variantes(json: String, caminhos: List<String>, lista: Boolean): Sequence<Pair<String, String>> = sequence {
        for (c in caminhos) {
            val ehTexto = partes(c).any { it in textos }
            // Num item do eixo de horas, "sumir" também põe null (a lista não encolhe): é a diferença de propósito.
            val itemDeTexto = ehTexto && partes(c).last().let { it == "*" || it.toIntOrNull() != null }
            for (v in tortos.filter { !(itemDeTexto && it == "sumir") } + if (ehTexto) emptyList() else listOf(JSONObject.NULL)) {
                val o: Any = if (lista) JSONArray(json) else JSONObject(json)
                trocar(o, partes(c), v)
                yield("$c=$v" to o.toString())
            }
        }
    }

    @Test fun tortosDaoAMesmaSaida() {
        var n = 0
        val metar = listOf("[0]", "[*]", "[*].temp", "[0].temp", "[2].temp", "[*].dewp", "[2].dewp", "[*].obsTime", "[2].obsTime", "[*].lat",
            "[2].lat", "[*].lon", "[6].lon", "[*].wxString", "[2].wxString", "[6].wxString", "[*].clouds", "[2].clouds", "[7].clouds[*]",
            "[7].clouds[1].cover", "[*].clouds[*].cover")
        for ((caso, json) in variantes(recurso("metar-estacoes.json"), metar, lista = true)) { mesmaSaidaMetar(caso, json); n++ }
        val chuva = listOf("hourly", "hourly.time", "hourly.time[3]", "hourly.*", "hourly.precipitation_probability_ecmwf_ifs025",
            "hourly.precipitation_probability_icon_global[*]", "hourly.precipitation_probability_gfs_seamless[5]", "daily", "daily.*",
            "daily.precipitation_probability_max_ecmwf_ifs025", "daily.precipitation_probability_mean_icon_global[*]",
            "daily.precipitation_probability_max_gfs_seamless[2]")
        for ((caso, json) in variantes(recurso("openmeteo-modelos.json"), chuva, lista = false)) { mesmaSaidaChuva(caso, json); n++ }
        assertTrue("só $n variações", n > 900)
        for (t in listOf("", "{", "[]", "[1]", "null", "7", "\"x\"", "{}", "[{}]", "[null,{\"temp\":null}]", """{"hourly":[]}""",
                """{"hourly":{"time":{}}}""", """{"hourly":{"time":[],"precipitation_probability_gfs_seamless":[]}}""")) {
            mesmaSaidaMetar(t, t); mesmaSaidaChuva(t, t)
        }
    }

    @Test fun nullNoEixoDeHorasViraVazioDePropósito() {
        val r = MultiModelRain.ler("""{"hourly":{"time":[null,"2026-12-02T10:00"],"precipitation_probability_icon_global":[10,20]}}""", modelos)!!
        assertEquals(listOf("", "2026-12-02T10:00"), r.horas)   // o getString dava o texto "null"
    }
}
