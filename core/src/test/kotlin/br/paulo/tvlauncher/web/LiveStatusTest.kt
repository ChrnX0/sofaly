package br.paulo.tvlauncher.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class LiveStatusTest {
    @Before fun limpa() = LiveStatus.clear()

    private val record = LiveChannels.byId("record-news")!!

    @Test fun canalDoYoutubeLePaginaLiveDoCanal() {
        var pedido: String? = null
        val s = LiveStatus.check(record, 1_000) { pedido = it; """{"text":"2.128"},{"text":" assistindo agora"}""" }
        assertEquals(LiveCheck.State.LIVE, s)
        assertEquals("https://www.youtube.com/@recordnews/live", pedido)
    }

    @Test fun erroDeRedeViraForaDoArSemLancar() {
        assertEquals(LiveCheck.State.OFFLINE, LiveStatus.check(record, 1_000) { null })
    }

    @Test fun guardaPorCincoMinutosENaoBuscaDeNovo() {
        var buscas = 0
        val f = { _: String -> buscas++; "assistindo agora" }
        LiveStatus.check(record, 1_000, f); LiveStatus.check(record, 1_000 + LiveCheck.CACHE_MS - 1, f)
        assertEquals(1, buscas)
        assertEquals(LiveCheck.State.LIVE, LiveStatus.cached(record, 1_000 + LiveCheck.CACHE_MS - 1))
        assertNull(LiveStatus.cached(record, 1_000 + LiveCheck.CACHE_MS))
        LiveStatus.check(record, 1_000 + LiveCheck.CACHE_MS, f)
        assertEquals(2, buscas)
    }
}
