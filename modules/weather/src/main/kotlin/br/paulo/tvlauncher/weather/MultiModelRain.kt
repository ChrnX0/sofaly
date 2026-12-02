package br.paulo.tvlauncher.weather

import br.paulo.tvlauncher.alarm.FaixaDias
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * A chance de chuva de vários modelos da Open-Meteo (?models=..., cada variável volta com o sufixo do modelo:
 * precipitation_probability_ecmwf_ifs025, ...; o eixo "time" é um só). Lida com o leitor de JSON das APIs ([ApiJson],
 * refatoração G, 02/12/2026; golden em MultiModelRainTest contra o leitor antigo de JSONObject). As chaves mudam com os
 * modelos pedidos, então fica na árvore do kotlinx em vez de uma classe por modelo.
 */
object MultiModelRain {
    /** [chuva] hora a hora (alinhada com [horas]) pela mediana dos modelos e [chuvaDias] por dia (null sem o "daily"). */
    class Result(val horas: List<String>, val chuva: List<Int>, val chuvaDias: List<Int>?)

    /** null se a resposta não tem "hourly" com "time" ou não traz nenhum dos [modelos] (quem chama cai no best_match). */
    fun ler(texto: String, modelos: List<String>): Result? {
        val raiz = runCatching { ApiJson.json.parseToJsonElement(texto) }.getOrNull() as? JsonObject ?: return null
        val h = raiz["hourly"] as? JsonObject ?: return null
        val tempo = h["time"] as? JsonArray ?: return null
        val arrays = modelos.mapNotNull { h["precipitation_probability_$it"] as? JsonArray }
        if (arrays.isEmpty()) return null
        // Null no eixo vira "" (o getString dava o texto "null"; nenhum dos dois casa com uma hora).
        val datas = tempo.map { (it as? JsonPrimitive)?.takeIf { p -> p !is JsonNull }?.content ?: if (it is JsonNull) "" else it.toString() }
        // A mesma conta do aviso de chuva (WeatherSource.mediana), para a HOME e o aviso nunca discordarem.
        val porModelo = arrays.map { valores(it, tempo.size) }
        val d = raiz["daily"] as? JsonObject
        fun porDia(campo: String) = d?.let { dj -> modelos.mapNotNull { dj["${campo}_$it"] as? JsonArray }.map { valores(it, it.size) } }
            ?.takeIf { it.isNotEmpty() }?.let { WeatherSource.mediana(it) }
        return Result(datas, WeatherSource.mediana(porModelo),
            FaixaDias.chanceDoDia(porDia("precipitation_probability_max"), porDia("precipitation_probability_mean")))
    }

    /** Os [n] primeiros valores de [a] (faltando ou null = null; negativo ou não número = null), como o optInt(i, -1) de antes. */
    private fun valores(a: JsonArray, n: Int): List<Int?> = (0 until n).map { i ->
        val e: JsonElement? = a.getOrNull(i)
        if (e == null || e is JsonNull) null else ApiJson.json.decodeFromJsonElement(TolerantInt, e)?.takeIf { it >= 0 }
    }
}
