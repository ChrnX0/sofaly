package br.paulo.tvlauncher.listen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A trava de endereço que saiu do OuvirServico (refatoração G, 04/12/2026). IPs literais: nenhum teste toca a rede. */
class EpisodeTextTest {
    @Test fun redeDaCasaEAparelhoFicamDeFora() {
        assertTrue(EpisodeText.blockedTarget("http://127.0.0.1:8080/painel"))
        assertTrue(EpisodeText.blockedTarget("http://192.168.0.10/cap.json"))
        assertTrue(EpisodeText.blockedTarget("http://10.0.0.5/t.vtt"))
    }

    @Test fun enderecoPublicoPassa() {
        assertFalse(EpisodeText.blockedTarget("https://1.1.1.1/cap.json"))
    }

    @Test fun enderecoQueNemEUrlEProibido() {
        assertTrue(EpisodeText.blockedTarget("isto não é url"))
    }

    @Test fun proibidoNemBaixa() {
        assertEquals(emptyList<Capitulos.Capitulo>(), EpisodeText.chapters("http://192.168.0.10/cap.json"))
    }
}
