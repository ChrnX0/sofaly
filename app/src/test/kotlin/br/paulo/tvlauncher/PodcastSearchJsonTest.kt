package br.paulo.tvlauncher

import br.paulo.tvlauncher.listen.PodcastBusca
import br.paulo.tvlauncher.listen.PodcastBusca.Resultado
import br.paulo.tvlauncher.listen.PodcastFeed
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Leitura tipada da busca de podcasts (PodcastSearchModels, refatoração G, 02/12/2026): a mesma saída do leitor antigo
 * (copiado aqui como [Antigo]) na resposta de exemplo de resources/podcasts (no formato que server/api/src/podcasts.js devolve) e nela com cada campo trocado por um tipo
 * errado, apagado ou null. Diferença de propósito, testada à parte: null num texto (ou numa categoria) é vazio.
 */
class PodcastSearchJsonTest {
    private fun recurso(n: String) = javaClass.getResource("/podcasts/$n")!!.readText()

    /** O leitor de antes, sem mudar uma linha (PodcastBusca.kt até 02/12/2026). */
    private object Antigo {
        fun ler(json: String?): List<Resultado> = runCatching {
            val a = JSONObject(json ?: return emptyList()).optJSONArray("feeds") ?: return emptyList()
            (0 until a.length()).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                val url = o.optString("url").trim()
                val t = PodcastFeed.limpar(o.optString("title"), 200)
                if (!PodcastFeed.urlValida(url) || t.isEmpty()) null
                else Resultado(url, t, PodcastFeed.limpar(o.optString("author"), 200), o.optString("image").takeIf { PodcastFeed.urlValida(it) }.orEmpty(),
                    if (o.has("explicit") && !o.isNull("explicit")) o.optBoolean("explicit") else true,
                    o.optJSONArray("categories")?.let { c -> (0 until c.length()).map { c.optString(it).trim() }.filter { it.isNotEmpty() } }.orEmpty())
            }.distinctBy { it.url }.take(PodcastBusca.MAX)
        }.getOrDefault(emptyList())
    }

    @Test fun respostaDeExemplo() {
        val l = PodcastBusca.ler(recurso("search.json"))
        assertEquals(listOf("Example News Daily", "Example Comedy Hour", "Trending Show"), l.map { it.titulo })
        assertEquals(listOf(false, true, true), l.map { it.explicito })   // sem o campo = explícito
        assertEquals(listOf(listOf("News", "Politics"), listOf("Comedy", "Improv"), listOf("Society", "7")), l.map { it.categorias })
        assertEquals("", l[1].capa)   // capa ftp: fora
        assertEquals(Antigo.ler(recurso("search.json")), l)
    }

    private val tortos: List<Any> = listOf("", "  ", "x", "12", "0", "true", "TRUE", "false", "https://x.example.org/f.xml", "ftp://x", 7, 0, 1, 2.9,
        true, false, JSONObject().put("a", 1), JSONArray().put("News").put(3).put(" "), JSONArray(), JSONObject(), "sumir")

    private val textos = setOf("url", "title", "author", "image")

    @Test fun cadaCampoTortoDaAMesmaSaida() {
        var n = 0
        val base = JSONObject(recurso("search.json"))
        for (campo in listOf("feeds", "feeds.0", "url", "title", "author", "image", "explicit", "categories")) {
            for (v in tortos + if (campo in textos) emptyList() else listOf(JSONObject.NULL)) for (alvo in listOf(-1, 0, 1, 2)) {
                val o = JSONObject(base.toString())
                val feeds = o.getJSONArray("feeds")
                when (campo) {
                    "feeds" -> if (v == "sumir") o.remove("feeds") else o.put("feeds", v)
                    "feeds.0" -> feeds.put(0, if (v == "sumir") JSONObject.NULL else v)
                    else -> for (i in 0 until feeds.length()) if (alvo < 0 || alvo == i) {
                        val f = feeds.getJSONObject(i)
                        if (v == "sumir") f.remove(campo) else f.put(campo, v)
                    }
                }
                val json = o.toString()
                assertEquals("$campo=$v alvo=$alvo", Antigo.ler(json), PodcastBusca.ler(json))
                n++
            }
        }
        assertTrue(n > 500)
        for (t in listOf("", "{", "[]", "null", "7", "\"x\"", "{}", """{"feeds":{}}""", """{"feeds":[1,null,"x"]}"""))
            assertEquals(t, Antigo.ler(t), PodcastBusca.ler(t))
    }

    @Test fun nullDeTextoViraVazioDePropósito() {
        // Antes: author null virava o autor "null" e uma categoria null virava a categoria "null".
        val r = PodcastBusca.ler("""{"feeds":[{"url":"https://a.org/f","title":"A","author":null,"image":null,"categories":["News",null]}]}""").single()
        assertEquals("", r.autor); assertEquals("", r.capa); assertEquals(listOf("News"), r.categorias)
    }
}
