package br.paulo.tvlauncher

import br.paulo.tvlauncher.player.Episodio
import br.paulo.tvlauncher.player.FichaFilme
import br.paulo.tvlauncher.player.FichaSerie
import br.paulo.tvlauncher.player.InfoExterna
import br.paulo.tvlauncher.player.M3u
import br.paulo.tvlauncher.player.Series
import br.paulo.tvlauncher.player.Vod
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Leitura tipada das fichas do Xtream (get_vod_info e get_series_info, XtreamModels, refatoração G, 02/12/2026): a mesma
 * saída do leitor antigo (JSONObject campo a campo, copiado aqui como [Antigo]) nas respostas de exemplo de
 * resources/xtream (no formato dos painéis, valores inventados) e nelas com cada campo usado trocado por um tipo errado,
 * apagado ou null. Diferença de propósito, testada à parte: null num campo de texto conta como ausente.
 */
class XtreamJsonTest {
    private fun recurso(n: String) = javaClass.getResource("/xtream/$n")!!.readText()

    /** O leitor de antes (Vod.lerFicha e Series.lerFicha até 02/12/2026), sem mudar uma linha. */
    private object Antigo {
        private fun numero(o: JSONObject, chave: String): Double? = when (val v = o.opt(chave)) {
            is Number -> v.toDouble()
            is String -> v.trim().replace(',', '.').toDoubleOrNull()
            else -> null
        }

        private fun texto(o: JSONObject, k: String) = o.optString(k, "").trim().takeIf { it != "null" }.orEmpty()

        fun cenas(info: JSONObject): List<String> = when (val b = info.opt("backdrop_path")) {
            is JSONArray -> (0 until b.length()).map { b.optString(it).trim() }
            is String -> listOf(b.trim())
            else -> emptyList()
        }.filter { M3u.urlAceita(it) }.distinct().take(Vod.MAX_CENAS)

        fun fichaFilme(json: String): FichaFilme? {
            val raiz = runCatching { JSONObject(json) }.getOrNull() ?: return null
            val info = raiz.optJSONObject("info") ?: return null
            fun txt(k: String) = info.optString(k, "").trim().takeIf { it != "null" }.orEmpty()
            val cenas = cenas(info)
            val fundo = cenas.firstOrNull().orEmpty()
            val segundos = numero(info, "duration_secs")
            val minutos = segundos?.let { (it / 60).toInt() } ?: txt("duration").let { Vod.duracaoTexto(it) }
            return FichaFilme(
                sinopse = (txt("plot").ifEmpty { txt("description") }).take(1500),
                elenco = txt("cast").ifEmpty { txt("actors") }.take(300),
                diretor = txt("director").take(120),
                trailer = Vod.linkTrailer(txt("youtube_trailer")),
                genero = txt("genre").take(120),
                duracaoMin = minutos?.takeIf { it in 1..1000 },
                lancamento = txt("releasedate").ifEmpty { txt("release_date") }.take(20),
                fundo = fundo,
                cenas = cenas,
                tmdb = InfoExterna.tmdbDoXtream(info) ?: raiz.optJSONObject("movie_data")?.let { InfoExterna.tmdbDoXtream(it) },
            )
        }

        fun fichaSerie(json: String): FichaSerie? {
            val raiz = runCatching { JSONObject(json) }.getOrNull() ?: return null
            val info = raiz.optJSONObject("info") ?: JSONObject()
            val listas = ArrayList<Pair<Int?, JSONArray>>()
            when (val e = raiz.opt("episodes")) {
                is JSONObject -> e.keys().forEach { k -> e.optJSONArray(k)?.let { listas += k.toIntOrNull() to it } }
                is JSONArray -> for (i in 0 until e.length()) e.optJSONArray(i)?.let { listas += null to it }
            }
            if (listas.isEmpty() && !raiz.has("info")) return null
            val porTemporada = HashMap<Int, MutableList<Episodio>>()
            var lidos = 0
            for ((tempChave, arr) in listas) {
                for (i in 0 until arr.length()) {
                    if (lidos >= Series.MAX_EPISODIOS) break
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.opt("id")?.toString()?.takeIf { it.isNotEmpty() && it != "null" } ?: continue
                    val inf = o.optJSONObject("info") ?: JSONObject()
                    val temporada = numero(o, "season")?.toInt() ?: tempChave ?: 1
                    val num = numero(o, "episode_num")?.toInt() ?: (i + 1)
                    val seg = numero(inf, "duration_secs")
                    lidos++
                    porTemporada.getOrPut(temporada) { ArrayList() } += Episodio(
                        id, temporada, num, texto(o, "title").take(300).ifEmpty { Series.episodioSemNome(num) }, Vod.extensaoSegura(texto(o, "container_extension")),
                        texto(inf, "plot").take(800),
                        (seg?.let { (it / 60).toInt() } ?: Vod.duracaoTexto(texto(inf, "duration")))?.takeIf { it in 1..600 },
                    )
                }
            }
            return FichaSerie(
                trailer = Vod.linkTrailer(texto(info, "youtube_trailer")),
                sinopse = texto(info, "plot").take(1500), elenco = texto(info, "cast").take(300), genero = texto(info, "genre").take(120),
                temporadas = porTemporada.toSortedMap().mapValues { (_, l) -> l.sortedBy { it.numero } },
                cenas = cenas(info),
                tmdb = InfoExterna.tmdbDoXtream(info),
            )
        }
    }

    private fun mesmaSaida(caso: String, json: String) {
        assertEquals(caso, Antigo.fichaFilme(json), Vod.lerFicha(json))
        assertEquals(caso, Antigo.fichaSerie(json), Series.lerFicha(json))
    }

    private val arquivos = listOf("vod-info.json", "vod-info-pobre.json", "series-info.json", "series-info-lista.json")

    @Test fun respostasDeExemplo() {
        val m = Vod.lerFicha(recurso("vod-info.json"))!!
        assertEquals(136, m.duracaoMin); assertEquals(603, m.tmdb); assertEquals(2, m.cenas.size)
        val p = Vod.lerFicha(recurso("vod-info-pobre.json"))!!
        assertEquals("Só a descrição.", p.sinopse); assertEquals(105, p.duracaoMin); assertEquals(12345, p.tmdb)   // tmdb da movie_data
        val s = Series.lerFicha(recurso("series-info.json"))!!
        assertEquals(listOf(0, 1, 2), s.temporadas.keys.toList()); assertEquals(1396, s.tmdb)
        assertEquals(listOf("9001", "9002", "9003"), s.temporadas[1]!!.map { it.id })
        assertEquals(47, s.temporadas[2]!!.single().duracaoMin)
        val l = Series.lerFicha(recurso("series-info-lista.json"))!!
        assertEquals("501", l.temporadas[1]!!.single().id); assertEquals(1, l.temporadas[2]!!.single().numero)   // "1,0" = 1
        for (n in arquivos) mesmaSaida(n, recurso(n))
    }

    /** Valores do tipo errado; "sumir" apaga o campo (num item de lista, põe null). */
    private val tortos: List<Any> = listOf("", "  ", "x", "12", "0", "-3", "2.9", "2,5", " 77 ", "12.7", "true", "FALSE", "null", "01:52:00",
        "1h 45min", "mkv", "https://image.tmdb.org/t/p/w1280/z.jpg", "vKQi3bBA1y8", 7, 0, -1, 2.9, 1e3, 3600.5, 1_487_889_741L, 4_294_967_297L,
        true, false, JSONObject().put("plot", "x"), JSONArray().put(1).put("b"), JSONArray().put("https://image.tmdb.org/t/p/w1280/y.jpg"),
        JSONArray().put(JSONObject().put("id", 4)), JSONArray(), JSONObject(), "sumir")

    /** Campos de texto em que null é a diferença de propósito (fora da troca por null). */
    private val textos = setOf("plot", "description", "cast", "actors", "director", "youtube_trailer", "genre", "duration", "releasedate",
        "release_date", "title", "container_extension")

    private fun trocar(raiz: Any, caminho: List<String>, v: Any) {
        val passo = caminho.first(); val resto = caminho.drop(1)
        when (raiz) {
            is JSONObject -> {
                if (passo == "*") { for (k in raiz.keys().asSequence().toList()) trocar(raiz, listOf(k) + resto, v); return }
                if (resto.isEmpty()) { if (v == "sumir") raiz.remove(passo) else raiz.put(passo, v); return }
                raiz.opt(passo)?.let { trocar(it, resto, v) }
            }
            is JSONArray -> {
                val idx = if (passo == "*") (0 until raiz.length()).toList() else listOf(passo.toIntOrNull() ?: return)
                for (i in idx) {
                    if (i >= raiz.length()) continue
                    if (resto.isEmpty()) { if (v == "sumir") raiz.put(i, JSONObject.NULL) else raiz.put(i, v) } else trocar(raiz.get(i), resto, v)
                }
            }
        }
    }

    private fun partes(c: String) = c.replace("[", ".").replace("]", "").split('.').filter { it.isNotEmpty() }

    @Test fun tortosDaoAMesmaSaida() {
        val info = listOf("plot", "description", "cast", "actors", "director", "youtube_trailer", "genre", "duration", "duration_secs", "releasedate",
            "release_date", "backdrop_path", "backdrop_path[*]", "backdrop_path[0]", "tmdb", "tmdb_id").map { "info.$it" } + listOf("info", "*")
        val ep = listOf("", ".id", ".season", ".episode_num", ".title", ".container_extension", ".info", ".info.plot", ".info.duration_secs", ".info.duration")
        val caminhos = mapOf(
            "vod-info.json" to info + listOf("movie_data", "movie_data.tmdb", "movie_data.tmdb_id"),
            "vod-info-pobre.json" to info + listOf("movie_data", "movie_data.tmdb_id"),
            "series-info.json" to info + listOf("episodes", "episodes.*", "episodes.1", "episodes.2[*]") +
                ep.map { "episodes.1[0]$it" } + ep.map { "episodes.*[*]$it" } + ep.map { "episodes.1[2]$it" },
            "series-info-lista.json" to info + listOf("episodes", "episodes[*]", "episodes[2]", "episodes[0][0]") + ep.map { "episodes[*][*]$it" })
        var n = 0
        for ((arq, cs) in caminhos) for (c in cs) {
            val p = partes(c)
            val ehTexto = p.last() in textos
            // Lista/objeto num campo de texto (ou no id) vira o JSON dele nos dois leitores, mas o Android escreve "/" como "\/":
            // lixo dos dois jeitos (uma sinopse que é uma lista), fora da comparação.
            for (v in tortos.filter { !((ehTexto || p.last() == "id") && (it is JSONArray || it is JSONObject) && "/" in it.toString()) } +
                    if (ehTexto) emptyList() else listOf<Any>(JSONObject.NULL)) {
                val o = JSONObject(recurso(arq)); trocar(o, p, v)
                mesmaSaida("$arq $c=$v", o.toString()); n++
            }
        }
        assertTrue("só $n variações", n > 2500)
        for (t in listOf("", "{", "[]", "null", "7", "\"x\"", "{}", """{"info":null}""", """{"info":[]}""", """{"episodes":{}}""",
                """{"episodes":[]}""", """{"episodes":{"1":[1,null,{}]}}""", """{"episodes":7,"info":{}}"""))
            mesmaSaida(t, t)
    }

    @Test fun nullDeTextoContaComoAusenteDePropósito() {
        // Antes o optString dava "null", que o leitor já jogava fora; o resultado é o mesmo, só não passa mais pelo texto "null".
        assertEquals("", Vod.lerFicha("""{"info":{"plot":null}}""")!!.sinopse)
        assertEquals("Episódio 3".takeIf { java.util.Locale.getDefault().language == "pt" } ?: "Episode 3",
            Series.lerFicha("""{"episodes":{"1":[{"id":"1","episode_num":3,"title":null}]}}""")!!.temporadas[1]!!.single().titulo)
        assertNull(Series.lerFicha("""{"episodes":{"1":[{"id":null}]}}""")!!.temporadas[1])
    }
}
