package br.paulo.tvlauncher

import br.paulo.tvlauncher.listen.Podcasts
import br.paulo.tvlauncher.player.RecommendedAddons
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AddonsPodcastsNullTest {
    @Test fun recommendedAddonsIgnoraIdNullAceitaKindNullERejeitaUrlComControle() {
        val l = RecommendedAddons.parse("""
            {"addons":[
              {"id":null,"url":"https://a.example/manifest.json","kind":"catalog"},
              {"id":"bom","url":"https://b.example/manifest.json","kind":null,"group":null},
              {"id":"ruim-url","url":"https://c.example/x\n/manifest.json","kind":"catalog"}
            ]}
        """.trimIndent())!!
        assertEquals(1, l.size)
        assertEquals("bom", l[0].id)
        assertEquals("catalog", l[0].kind)
        assertEquals("other", l[0].group)
    }

    @Test fun podcastsDeJsonNaoTransformaNullEmTextoNull() {
        val ass = Podcasts.assinaturasDeJsonOuNull("""
            {"assinaturas":[{"url":"https://pod.example/rss","titulo":null,"autor":null,"etag":null,"modificado":null}]}
        """.trimIndent())!!
        assertEquals(1, ass.size)
        assertEquals("https://pod.example/rss", ass[0].titulo)
        assertEquals("", ass[0].autor)
        assertEquals("", ass[0].etag)
        assertEquals("", ass[0].modificado)

        val pos = Podcasts.posicoesDeJsonOuNull("""
            [{"feed":null,"guid":"g1","ms":10},{"feed":"https://pod.example/rss","guid":"g2","titulo":null,"podcast":null}]
        """.trimIndent())!!
        assertEquals(1, pos.size)
        val p = pos.values.single()
        assertEquals("", p.titulo)
        assertEquals("", p.podcast)

        val feed = Podcasts.feedDeJson("""
            {"titulo":null,"autor":null,"categorias":[null,"News"],
             "episodios":[{"url":"https://pod.example/ep1.mp3","guid":null,"titulo":null,"capitulos":null}]}
        """.trimIndent())!!
        assertEquals("", feed.titulo)
        assertEquals("", feed.autor)
        assertEquals(listOf("News"), feed.categorias)
        assertEquals("https://pod.example/ep1.mp3", feed.episodios[0].guid)
        assertEquals("", feed.episodios[0].titulo)
        assertEquals("", feed.episodios[0].capitulos)
        assertTrue(feed.episodios[0].transcricoes.isEmpty())
    }
}
