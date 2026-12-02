package br.paulo.tvlauncher

import br.paulo.tvlauncher.player.LegendaExterna
import br.paulo.tvlauncher.player.LegendaExterna.Candidata
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Leitura tipada do OpenSubtitles (SubtitleModels, refatoração G, 02/12/2026): a mesma saída do leitor antigo (JSONObject
 * campo a campo, copiado aqui como [Antigo]) nas respostas de exemplo de resources/opensubtitles (no formato da API REST)
 * e nelas com cada campo usado trocado por um tipo errado, apagado ou null. Diferença de propósito, testada à parte: null
 * num campo de texto é vazio (antes, o texto "null" virava nome de arquivo, idioma, token ou mensagem de erro).
 */
class SubtitleJsonTest {
    private fun recurso(n: String) = javaClass.getResource("/opensubtitles/$n")!!.readText()

    /** O leitor de antes, sem mudar uma linha (LegendaExterna.kt até 02/12/2026). */
    private object Antigo {
        fun lerBusca(json: String, idioma: String = "pt"): List<Candidata> {
            val preferida = LegendaExterna.idiomasBusca(idioma).substringBefore(',')
            val dados = runCatching { JSONObject(json).optJSONArray("data") }.getOrNull() ?: return emptyList()
            val saida = ArrayList<Candidata>()
            for (i in 0 until dados.length()) {
                val a = dados.optJSONObject(i)?.optJSONObject("attributes") ?: continue
                val arquivos = a.optJSONArray("files") ?: continue
                val f = arquivos.optJSONObject(0) ?: continue
                val id = f.optLong("file_id", -1).takeIf { it > 0 } ?: continue
                val nome = (a.optString("release").takeIf { it.isNotBlank() && it != "null" } ?: f.optString("file_name")).trim().take(120)
                saida += Candidata(id, a.optString("language").lowercase(), nome, a.optInt("download_count", 0), a.optBoolean("hearing_impaired", false),
                    a.optBoolean("moviehash_match", false))
            }
            return saida.sortedWith(compareBy<Candidata>({ !it.bateHash }, { it.idioma != preferida }, { it.surdos }, { -it.baixadas }))
                .take(LegendaExterna.MAX_RESULTADOS)
        }

        fun lerDownload(json: String): String? = runCatching { JSONObject(json).optString("link") }.getOrNull()
            ?.takeIf { it.startsWith("https://") }

        fun lerToken(json: String): String? = runCatching { JSONObject(json).optString("token") }.getOrNull()?.takeIf { it.isNotBlank() }

        fun lerErro(json: String?): String? = runCatching { JSONObject(json ?: return null).optString("message") }.getOrNull()
            ?.takeIf { it.isNotBlank() }?.take(160)
    }

    @Test fun respostasDeExemplo() {
        val l = LegendaExterna.lerBusca(recurso("search.json"))
        assertEquals(listOf(6283105L, 6283300L, 6283200L, 6283301L).take(3), l.map { it.arquivo }.take(3))
        assertEquals("Duna.BR.srt", l[1].nome)          // release vazio: vale o nome do arquivo
        assertEquals("Duna.2021.PT.srt", l[2].nome)     // release null também
        assertEquals(300, l[1].baixadas)                // número entre aspas
        assertEquals("https://www.opensubtitles.com/download/ABC123/subfile/Dune.srt", LegendaExterna.lerDownload(recurso("download.json")))
        assertEquals("eyJhbGciOiJIUzI1NiJ9.exemplo.assinatura", LegendaExterna.lerToken(recurso("login.json")))
        assertTrue(LegendaExterna.acabouLimite(406, recurso("error.json")))
        assertTrue(LegendaExterna.acabouLimite(403, recurso("error.json")))
        for (n in listOf("search.json", "download.json", "login.json", "error.json")) mesmaSaida(n, recurso(n))
    }

    private fun mesmaSaida(caso: String, json: String) {
        for (idioma in listOf("pt", "en", "es")) assertEquals("$caso $idioma", Antigo.lerBusca(json, idioma), LegendaExterna.lerBusca(json, idioma))
        assertEquals(caso, Antigo.lerDownload(json), LegendaExterna.lerDownload(json))
        assertEquals(caso, Antigo.lerToken(json), LegendaExterna.lerToken(json))
        assertEquals(caso, Antigo.lerErro(json), LegendaExterna.lerErro(json))
    }

    /** Valores do tipo errado; "sumir" apaga o campo. */
    private val tortos: List<Any> = listOf("", "  ", "x", "12", "0", "-3", "2.9", " 77 ", "12.7", "true", "FALSE", "pt-BR", "PT-PT", "null",
        "https://exemplo.invalid/a.srt", "http://exemplo.invalid/a.srt", 7, 0, -1, 2.9, 1e3, 9_007_199_254_740_993L, true, false,
        JSONObject().put("a", 1), JSONArray().put(1).put("b"), JSONArray().put(JSONObject().put("file_id", 5)), JSONArray(), JSONObject(), "sumir")

    private val textos = setOf("release", "language", "file_name", "link", "token", "message")

    private fun trocar(raiz: Any, caminho: List<String>, v: Any) {
        val passo = caminho.first(); val resto = caminho.drop(1)
        when (raiz) {
            is JSONObject -> {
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

    private fun variantes(json: String, caminhos: List<String>): Sequence<Pair<String, String>> = sequence {
        for (c in caminhos) {
            val texto = partes(c).last() in textos
            // Inteiro fora do Int só no file_id (Long, exato): num campo Int o optInt dava o resto da divisão e o
            // TolerantInt fica no limite (diferença de propósito, ver o KDoc dele).
            val enorme = 9_007_199_254_740_993L
            for (v in tortos.filter { it != enorme || c.endsWith("file_id") } + if (texto) emptyList() else listOf(JSONObject.NULL)) {
                val o = JSONObject(json); trocar(o, partes(c), v)
                yield("$c=$v" to o.toString())
            }
        }
    }

    @Test fun tortosDaoAMesmaSaida() {
        val busca = listOf("data", "data[0]", "data[*].attributes", "data[0].attributes", "data[*].attributes.files", "data[0].attributes.files",
            "data[*].attributes.files[0]", "data[2].attributes.files[0]", "data[*].attributes.files[0].file_id", "data[0].attributes.files[0].file_id",
            "data[2].attributes.files[0].file_id", "data[*].attributes.files[0].file_name", "data[*].attributes.release", "data[0].attributes.release",
            "data[*].attributes.language", "data[1].attributes.language", "data[*].attributes.download_count", "data[2].attributes.download_count",
            "data[*].attributes.hearing_impaired", "data[1].attributes.hearing_impaired", "data[*].attributes.moviehash_match",
            "data[0].attributes.moviehash_match")
        var n = 0
        for ((arq, caminhos) in listOf("search.json" to busca, "download.json" to listOf("link", "message"), "login.json" to listOf("token", "user"),
                "error.json" to listOf("message"))) for ((caso, json) in variantes(recurso(arq), caminhos)) { mesmaSaida("$arq $caso", json); n++ }
        assertTrue(n > 700)
        for (t in listOf("", "{", "[]", "[1]", "null", "7", "\"x\"", "{}", """{"data":{}}""", """{"data":[7,null,{"attributes":[]}]}"""))
            mesmaSaida(t, t)
        assertNull(LegendaExterna.lerErro(null))
        val enorme = LegendaExterna.lerBusca("""{"data":[{"attributes":{"download_count":9007199254740993,"files":[{"file_id":9007199254740993}]}}]}""")
        assertEquals(9_007_199_254_740_993L, enorme.single().arquivo)   // id grande exato (não passa por Double)
        assertEquals(Int.MAX_VALUE, enorme.single().baixadas)
    }

    @Test fun nullDeTextoViraVazioDePropósito() {
        // Antes (org.json do Android): nome de arquivo "null", idioma "null", token "null" e erro "null".
        val l = LegendaExterna.lerBusca("""{"data":[{"attributes":{"language":null,"release":null,"files":[{"file_id":5,"file_name":null}]}}]}""")
        assertEquals(listOf(Candidata(5, "", "", 0, false)), l)
        assertNull(LegendaExterna.lerToken("""{"token":null}"""))
        assertNull(LegendaExterna.lerErro("""{"message":null}"""))
    }
}
