package br.paulo.onetv.celular

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NowPlayingCardTest {
    private fun tocando(vararg pares: Pair<String, Any>) = JSONObject().put("ligado", true).apply { pares.forEach { put(it.first, it.second) } }

    @Test fun semNadaOCartaoSome() {
        assertNull(NowPlayingCard.from(null))
        assertNull(NowPlayingCard.from(JSONObject().put("ligado", false)))
        assertNull(NowPlayingCard.from(tocando("nada" to true, "acesso" to true)))
        assertNull("sem título não há o que mostrar", NowPlayingCard.from(tocando("titulo" to "  ")))
    }

    @Test fun filmeComBarraEMinutosQueFaltam() {
        val c = NowPlayingCard.from(tocando("titulo" to "Filme", "app" to "Netflix", "tocando" to true,
            "posicao_ms" to 30 * 60_000L, "duracao_ms" to 90 * 60_000L, "capa" to true))!!
        assertEquals(1f / 3, c.fraction!!, 0.001f)
        assertEquals(60, c.minutesLeft)
        assertFalse(c.live)
        assertTrue(c.playing && c.hasCover)
    }

    @Test fun ultimoSegundoAindaDizUmMinuto() {
        val c = NowPlayingCard.from(tocando("titulo" to "x", "posicao_ms" to 59_000L, "duracao_ms" to 60_000L))!!
        assertEquals(1, c.minutesLeft)
    }

    @Test fun aoVivoSemBarra() {
        val c = NowPlayingCard.from(tocando("titulo" to "Rádio", "posicao_ms" to 1000L, "duracao_ms" to -1L))!!
        assertTrue(c.live)
        assertNull(c.fraction)
        assertNull(c.minutesLeft)
    }

    /** Podcast e ruído do Sofaly (e app que não diz a posição) não são "ao vivo": a TV só não mandou o tempo. */
    @Test fun semPosicaoSoRadioEAoVivo() {
        assertFalse(NowPlayingCard.from(tocando("titulo" to "Episódio", "tipo" to "podcast"))!!.live)
        assertFalse(NowPlayingCard.from(tocando("titulo" to "Chuva", "tipo" to "ruido"))!!.live)
        assertFalse(NowPlayingCard.from(tocando("titulo" to "x", "posicao_ms" to -1L, "duracao_ms" to -1L))!!.live)
        assertTrue(NowPlayingCard.from(tocando("titulo" to "Rádio", "tipo" to "radio"))!!.live)
    }

    /** O título chega antes da capa (o app da TV ainda baixava a imagem): quando ela aparece, tem de ser baixada. */
    @Test fun capaQueChegaDepoisDoTituloMudaAChave() {
        val sem = NowPlayingCard.from(tocando("titulo" to "A", "app" to "Y"))!!
        val com = NowPlayingCard.from(tocando("titulo" to "A", "app" to "Y", "capa" to true))!!
        assertTrue(sem.coverKey != com.coverKey)
    }

    @Test fun camposAusentesViramDesconhecido() {
        val c = NowPlayingCard.from(tocando("titulo" to "x"))!!
        assertEquals(-1L, c.positionMs)
        assertNull(c.fraction)
        assertFalse(c.playing)
    }

    @Test fun capaSoMudaQuandoMudaOQueToca() {
        val a = NowPlayingCard.from(tocando("titulo" to "A", "app" to "Y", "posicao_ms" to 1L))!!
        val b = NowPlayingCard.from(tocando("titulo" to "A", "app" to "Y", "posicao_ms" to 9000L))!!
        assertEquals(a.coverKey, b.coverKey)
        assertTrue(a.coverKey != NowPlayingCard.from(tocando("titulo" to "B", "app" to "Y"))!!.coverKey)
    }

    @Test fun botoesCaemNaTeclaSoQuandoATeclaResolve() {
        assertTrue(NowPlayingCard.fallbackToKey(409))
        assertTrue(NowPlayingCard.fallbackToKey(404))
        assertTrue(NowPlayingCard.fallbackToKey(0))
        assertFalse(NowPlayingCard.fallbackToKey(401))
        assertFalse(NowPlayingCard.fallbackToKey(200))
        assertEquals("play", NowPlayingCard.Companion.Button.TOGGLE.key)
        // As teclas de reserva também precisam existir na TV (ControleModoTest.teclasExistemNoPainelDaTv).
        for (b in NowPlayingCard.Companion.Button.values()) assertTrue(b.key == "play" || b.key in ControleTeclas.TODAS)
    }

    @Test fun campoNullNaoViraTextoLiteral() {
        assertNull(NowPlayingCard.from(tocando("titulo" to JSONObject.NULL)))
        val c = NowPlayingCard.from(tocando("titulo" to "Filme", "artista" to JSONObject.NULL, "app" to JSONObject.NULL))!!
        assertEquals("", c.artist)
        assertEquals("", c.app)
    }
}
