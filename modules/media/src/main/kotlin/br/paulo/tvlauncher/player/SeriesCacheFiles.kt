package br.paulo.tvlauncher.player

import br.paulo.tvlauncher.optText
import br.paulo.tvlauncher.takeSafe
import br.paulo.tvlauncher.JsonEmFluxo
import org.json.JSONArray
import org.json.JSONObject

// O cache das séries em arquivo (sem senha), como extensões de Series: quem chama continua com Series.x(...).
// Saiu de PlayerSeries.kt (Refatoração G, fase 5).

fun Series.seriesParaJson(series: List<Serie>): String = JSONArray().apply {
    series.forEach { s ->
        put(JSONObject().put("i", s.id).put("n", s.nome).put("g", s.grupo).put("c", s.capa).put("r", s.nota?.toDouble() ?: 0.0)
            .put("a", s.ano ?: 0).put("m", s.atualizada).put("t", s.tmdb ?: 0))
    }
}.toString()

/** Grava o cache aos poucos (ver [Vod.escreverFilmes]); o formato é o de [seriesParaJson]. */
fun Series.escreverSeries(series: List<Serie>, w: java.io.Writer) {
    w.write("[")
    series.forEachIndexed { i, s ->
        if (i > 0) w.write(",")
        w.write("{\"i\":"); w.write(JSONObject.quote(s.id)); w.write(",\"n\":"); w.write(JSONObject.quote(s.nome))
        w.write(",\"g\":"); w.write(JSONObject.quote(s.grupo)); w.write(",\"c\":"); w.write(JSONObject.quote(s.capa))
        w.write(",\"r\":"); w.write((s.nota ?: 0f).toString()); w.write(",\"a\":"); w.write((s.ano ?: 0).toString())
        w.write(",\"m\":"); w.write(s.atualizada.toString()); w.write(",\"t\":"); w.write((s.tmdb ?: 0).toString()); w.write("}")
    }
    w.write("]")
}

fun Series.seriesDeJson(texto: String?, fonteId: String): List<Serie> = lerCache(java.io.StringReader(texto ?: return emptyList()), fonteId)

fun Series.seriesDeArquivo(arquivo: java.io.File, fonteId: String): List<Serie> =
    runCatching { arquivo.bufferedReader(Charsets.UTF_8).use { lerCache(it, fonteId) } }.getOrDefault(emptyList())

private fun lerCache(r: java.io.Reader, fonteId: String): List<Serie> = runCatching {
    val saida = ArrayList<Serie>()
    val unicos = HashMap<String, String>()   // uma só cópia de cada categoria
    for (o in JsonEmFluxo.objetos(r)) {
        val id = o.optText("i").ifEmpty { continue }
        saida += Serie(id, fonteId, o.optText("n"), o.optText("g").let { unicos.getOrPut(it) { it } }, o.optText("c").takeIf { M3u.urlAceita(it) }.orEmpty(),
            o.optDouble("r", 0.0).toFloat().takeIf { it > 0f }, o.optInt("a").takeIf { it > 0 }, o.optLong("m"), o.optInt("t").takeIf { it > 0 })
    }
    saida
}.getOrDefault(emptyList())

fun Series.ultimosParaJson(u: Map<String, UltimoEpisodio>): String = JSONObject().apply {
    u.forEach { (k, v) ->
        put(k, JSONObject().put("e", v.episodioId).put("t", v.temporada).put("n", v.numero).put("ti", v.titulo.takeSafe(120))
            .put("x", v.extensao).put("q", v.quando))
    }
}.toString()

fun Series.ultimosDeJson(texto: String?): Map<String, UltimoEpisodio> {
    val o = runCatching { JSONObject(texto ?: return emptyMap()) }.getOrNull() ?: return emptyMap()
    val saida = LinkedHashMap<String, UltimoEpisodio>()
    for (k in o.keys()) {
        val v = o.optJSONObject(k) ?: continue
        val e = v.optText("e")
        if (e.isEmpty()) continue
        saida[k] = UltimoEpisodio(e, v.optInt("t"), v.optInt("n"), v.optText("ti"), Vod.extensaoSegura(v.optText("x")), v.optLong("q"))
    }
    return saida
}

/** Guarda o último episódio aberto da série; mantém só as 200 séries mais recentes. */
fun Series.registrarUltimo(u: Map<String, UltimoEpisodio>, serieChave: String, e: UltimoEpisodio): Map<String, UltimoEpisodio> {
    val novo = LinkedHashMap(u); novo[serieChave] = e
    return if (novo.size <= 200) novo else novo.entries.sortedByDescending { it.value.quando }.take(200).associate { it.key to it.value }
}
