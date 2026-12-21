package br.paulo.tvlauncher

import br.paulo.tvlauncher.listen.Radios
import br.paulo.tvlauncher.listen.Radios.Radio
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Leitura tipada do radio-browser (refatoração G, 02/12/2026): a mesma saída do leitor antigo (JSONObject campo a
 * campo, copiado aqui como [Antigo]) em respostas reais guardadas em resources/radios (capturadas em 02/12/2026; os IPs
 * dos espelhos trocados por IPs de documentação) e nas mesmas respostas com cada campo trocado por um tipo errado.
 * Diferença de propósito, testada à parte: null num campo de texto é vazio (o antigo lia o texto "null").
 */
class RadioBrowserJsonTest {
    private fun recurso(n: String) = javaClass.getResource("/radios/$n")!!.readText()

    /** O leitor de antes, sem mudar uma linha (Radios.kt até 02/12/2026). */
    private object Antigo {
        fun servidores(json: String?): List<String> = runCatching {
            val a = JSONArray(json ?: return emptyList())
            (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optString("name")?.takeIf { n -> n.endsWith(".radio-browser.info") } }.distinct()
        }.getOrDefault(emptyList())

        fun estacoes(json: String?): List<Radio> = runCatching {
            val a = JSONArray(json ?: return emptyList())
            val vistos = HashSet<String>()
            val estados = HashMap<String, HashSet<String>>()
            (0 until a.length()).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                if (o.has("lastcheckok") && o.optInt("lastcheckok", 1) != 1) return@mapNotNull null
                val url = o.optString("url_resolved").ifBlank { o.optString("url") }.trim()
                val nome = o.optString("name").replace(Regex("\\s+"), " ").trim()
                if (nome.isEmpty() || !Radios.enderecoValido(url)) return@mapNotNull null
                val n = nome.lowercase()
                // Mudança de propósito (10/12/2026): mesmo nome+país em estados diferentes são rádios diferentes (Radios.homonimaDoMesmoLugar).
                val repetidaPorUrl = !vistos.add("$n|$url")
                val repetidaPorNome = Radios.homonimaDoMesmoLugar(estados, "$n|pais:" + o.optString("countrycode").lowercase(), o.optString("state"))
                if (repetidaPorUrl || repetidaPorNome) return@mapNotNull null
                Radio(o.optString("stationuuid").ifBlank { "url:" + url.hashCode() }, nome.take(80), url, o.optString("countrycode"),
                    o.optString("tags").split(',').map { it.trim() }.filter { it.isNotEmpty() }.take(3).joinToString(", "),
                    o.optInt("bitrate"), o.optString("codec"), Radios.logoValido(o.optString("favicon")),
                    // Mudança de propósito (09/12/2026): o lugar só vale com as duas coordenadas (Radios.lugarOuNaN).
                    Radios.lugarOuNaN(o.optDouble("geo_lat", Double.NaN).takeIf { !it.isNaN() },
                        o.optDouble("geo_long", Double.NaN).takeIf { !it.isNaN() }).let { it.first },
                    Radios.lugarOuNaN(o.optDouble("geo_lat", Double.NaN).takeIf { !it.isNaN() },
                        o.optDouble("geo_long", Double.NaN).takeIf { !it.isNaN() }).let { it.second })
            }
        }.getOrDefault(emptyList())

        fun paises(json: String?): List<Triple<String, String, Int>> = runCatching {
            val a = JSONArray(json ?: return emptyList())
            (0 until a.length()).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                val c = o.optString("iso_3166_1").ifBlank { o.optString("countrycode") }
                if (c.length != 2) null else Triple(c.uppercase(), o.optString("name"), o.optInt("stationcount"))
            }.filter { it.third > 0 }
        }.getOrDefault(emptyList())
    }

    /** Radio é data class com Double: NaN == NaN no equals da data class (compara os bits), então a lista compara direto. */
    private fun mesmas(caso: String, json: String) {
        assertEquals("estações: $caso", Antigo.estacoes(json), Radios.estacoes(json))
    }

    @Test fun respostasReais() {
        for (n in listOf("stations-br.json", "stations-jazz.json")) {
            val json = recurso(n)
            val novo = Radios.estacoes(json)
            assertTrue("$n leu poucas: ${novo.size}", novo.size >= 40)
            mesmas(n, json)
        }
        val paises = recurso("countries.json")
        assertTrue(Radios.paises(paises).size > 100)
        assertEquals(Antigo.paises(paises), Radios.paises(paises))
        val servidores = recurso("servers.json")
        assertEquals(listOf("de1.api.radio-browser.info"), Radios.servidores(servidores))
        assertEquals(Antigo.servidores(servidores), Radios.servidores(servidores))
    }

    /** Valores do tipo errado (o null de texto fica no teste da diferença de propósito). */
    private val tortos: List<Any> = listOf("", "  ", "x", "128", "1", "0", "-3.5", "1e2", 7, 0, 1, -1, 2.9, 1e3, true, false,
        JSONObject().put("a", 1), JSONArray().put(1).put("b"))

    @Test fun cadaCampoTortoDaAMesmaSaida() {
        val base = JSONArray(recurso("stations-br.json"))
        val campos = listOf("stationuuid", "name", "url", "url_resolved", "countrycode", "tags", "bitrate", "codec", "favicon",
            "geo_lat", "geo_long", "lastcheckok")
        var casos = 0
        for (campo in campos) for (v in tortos + listOf("sumir")) {
            val a = JSONArray(base.toString())
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                if (i % 3 != 0) continue   // um terço das estações muda; as outras seguem reais (a deduplicação conta)
                if (v == "sumir") o.remove(campo) else o.put(campo, v)
            }
            // Campos que ficam null de verdade (geo_*) já estão na resposta real; o null dos numéricos vale igual nos dois.
            mesmas("$campo=$v", a.toString())
            casos++
        }
        // Números: null explícito dá o mesmo padrão nos dois leitores.
        for (campo in listOf("bitrate", "geo_lat", "geo_long", "lastcheckok")) {
            val a = JSONArray(base.toString()); for (i in 0 until a.length()) a.getJSONObject(i).put(campo, JSONObject.NULL)
            mesmas("$campo=null", a.toString()); casos++
        }
        assertTrue(casos > 200)
    }

    @Test fun listaTortaDaAMesmaSaida() {
        for (t in listOf("", "{", "[]", "{}", "null", "7", "[1,\"x\",null,[]]", """[{"name":"A","url":"https://s.example/a"},3]""",
                """{"name":"A"}""", "[{\"stationuuid\":\"u\",\"name\":\"A\",\"url_resolved\":\"https://s.example/a\",\"lastcheckok\":\"1\"}]")) {
            mesmas(t, t)
            assertEquals(t, Antigo.paises(t), Radios.paises(t))
            assertEquals(t, Antigo.servidores(t), Radios.servidores(t))
        }
        assertEquals(emptyList<Radio>(), Radios.estacoes(null))
    }

    @Test fun nullDeTextoViraVazioDePropósito() {
        // Antes: nome "null" virava uma rádio chamada "null"; id null virava o id "null" (todas iguais nas favoritas).
        val json = """[{"stationuuid":null,"name":"Rádio B","url_resolved":null,"url":"https://s.example/b","countrycode":null,"tags":null,"codec":null},
                       {"stationuuid":"u2","name":null,"url_resolved":"https://s.example/n"}]"""
        val l = Radios.estacoes(json)
        assertEquals(1, l.size)
        val r = l[0]
        // url_resolved null: antes "null" (endereço inválido) derrubava a rádio; agora vale o url.
        assertEquals("https://s.example/b", r.url)
        assertEquals("url:" + "https://s.example/b".hashCode(), r.id)
        assertEquals(listOf("", "", ""), listOf(r.pais, r.tags, r.codec))
        assertEquals(listOf(Triple("BR", "Brasil", 3)),
            Radios.paises("""[{"name":"Brasil","iso_3166_1":null,"countrycode":"br","stationcount":3}]"""))
    }
}
