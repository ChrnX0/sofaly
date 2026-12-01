package br.paulo.tvlauncher

import br.paulo.tvlauncher.player.Canal
import br.paulo.tvlauncher.player.CanalOficial
import br.paulo.tvlauncher.player.CanalOficiais
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CanalOficialTest {
    private fun oficial(id: String, nome: String = "TV $id", pais: String = "br", guia: String = "") = CanalOficial(
        id = id, nome = nome, pais = pais, url = "https://tv.example/$id.m3u8", guiaId = guia,
        fonte = "https://tv.example/ao-vivo", enviadoPor = "equipe", conferidoEm = "2026-12-01",
    )

    @Test fun listaDeFabricaComecaVazia() = assertTrue(CanalOficiais.DE_FABRICA.isEmpty())

    @Test fun validoPedeFonteQuemEnviouEDataConferida() {
        assertTrue(CanalOficiais.valido(oficial("a")))
        assertFalse(CanalOficiais.valido(oficial("a").copy(fonte = "")))
        assertFalse(CanalOficiais.valido(oficial("a").copy(enviadoPor = " ")))
        assertFalse(CanalOficiais.valido(oficial("a").copy(conferidoEm = "01/12/2026")))
        assertFalse(CanalOficiais.valido(oficial("a").copy(url = "rtmp://x/y")))
        assertFalse(CanalOficiais.valido(oficial("a").copy(pais = "bra")))
    }

    @Test fun limparTiraInvalidoERepetido() {
        val r = CanalOficiais.limpar(listOf(oficial("a"), oficial("a", nome = "outro"), oficial("b").copy(url = "")))
        assertEquals(listOf("a"), r.map { it.id })
        assertEquals("TV a", r[0].nome)
    }

    @Test fun viraCanalComIdProprioEGrupoDoPais() {
        val c = CanalOficiais.paraCanal(oficial("sen", guia = "senado.br").copy(regiao = "df"), 7)
        assertEquals("oficial:sen", c.id)
        assertEquals("BR · DF", c.grupo)
        assertEquals(7, c.numero)
        assertEquals("senado.br", c.guiaId)
    }

    @Test fun porPaisOrdenaPaisesENomes() {
        val r = CanalOficiais.porPais(listOf(oficial("z", "Zeta", "pt"), oficial("b", "Beta", "br"), oficial("a", "Álfa", "br")))
        assertEquals(listOf("br", "pt"), r.keys.toList())
        assertEquals(listOf("Álfa", "Beta"), r["br"]!!.map { it.nome })
    }

    @Test fun juntarNaoRepeteCanalQueOUsuarioJaTem() {
        val meu = listOf(
            Canal(id = "x:1", nome = "TV Senado", numero = 5, url = "https://u/1"),
            Canal(id = "x:2", nome = "Outro", numero = 9, url = "https://u/2", guiaId = "g.camara"),
        )
        val cat = listOf(
            oficial("sen", nome = "TV SENADO"),        // mesmo nome (maiúscula) -> some
            oficial("cam", nome = "TV Câmara", guia = "g.camara"),  // mesmo guia -> some
            oficial("bra", nome = "TV Brasil"),
        )
        val r = CanalOficiais.juntar(meu, cat)
        assertEquals(listOf("x:1", "x:2", "oficial:bra"), r.map { it.id })
        assertEquals(10, r.last().numero)
    }

    @Test fun comListaDeFabricaVaziaOsCanaisDoUsuarioFicamIguais() {
        val meu = listOf(Canal(id = "x:1", nome = "A", numero = 1, url = "https://u/1"))
        assertEquals(meu, CanalOficiais.juntar(meu, CanalOficiais.DE_FABRICA))
    }

    @Test fun dosPaisesVazioMostraTodosEEscolhaFiltra() {
        val l = listOf(oficial("a", pais = "br"), oficial("b", pais = "pt"), oficial("c", pais = "BR"))
        assertEquals(3, CanalOficiais.dosPaises(l, emptySet()).size)
        assertEquals(listOf("a", "c"), CanalOficiais.dosPaises(l, setOf("br")).map { it.id })
        assertEquals(listOf("b"), CanalOficiais.dosPaises(l, setOf(" PT ")).map { it.id })
        assertTrue(CanalOficiais.dosPaises(l, setOf("us")).isEmpty())
    }
}
