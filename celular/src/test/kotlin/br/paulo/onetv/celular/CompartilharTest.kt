package br.paulo.onetv.celular

import br.paulo.onetv.celular.Compartilhar.Tipo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Item 16 (Brainstorm 26/11/2026): foto, vídeo e arquivo pelo "Compartilhar" do celular. */
class CompartilharTest {
    @Test fun tipoPeloMimeOuPelaExtensao() {
        assertEquals(Tipo.IMAGEM, Compartilhar.tipo("image/heic", "x.heic"))
        assertEquals(Tipo.VIDEO, Compartilhar.tipo("video/mp4", "viagem"))
        assertEquals(Tipo.AUDIO, Compartilhar.tipo("AUDIO/OGG", "nota"))
        assertEquals(Tipo.VIDEO, Compartilhar.tipo(null, "Viagem.MKV"))
        assertEquals(Tipo.AUDIO, Compartilhar.tipo("application/octet-stream", "audio.opus"))
        assertEquals(Tipo.OUTRO, Compartilhar.tipo("application/pdf", "conta.pdf"))
    }

    @Test fun soTocaOQueATvAbre() {
        assertTrue(Compartilhar.tocavel(Tipo.VIDEO, "a.mp4"))
        assertFalse(Compartilhar.tocavel(Tipo.VIDEO, "a.3gp"))   // a TV responderia 415: só guarda
        assertTrue(Compartilhar.tocavel(Tipo.AUDIO, "a.opus"))
        assertFalse(Compartilhar.tocavel(Tipo.OUTRO, "a.mp4"))
    }

    @Test fun pastaPorTipo() {
        assertEquals("Pictures", Compartilhar.pasta(Tipo.IMAGEM))
        assertEquals("Movies", Compartilhar.pasta(Tipo.VIDEO))
        assertEquals("Movies", Compartilhar.pasta(Tipo.AUDIO))
        assertEquals("Download", Compartilhar.pasta(Tipo.OUTRO))
    }

    @Test fun nomeQueATvAceita() {
        assertEquals("a_b_c.jpg", Compartilhar.nomeSeguro("a/b\\c.jpg", "image/jpeg"))
        assertEquals("IMG_2031.jpg", Compartilhar.nomeSeguro("IMG_2031", "image/jpeg"))
        assertEquals("arquivo.mp4", Compartilhar.nomeSeguro(null, "video/mp4"))
        assertEquals("arquivo", Compartilhar.nomeSeguro("   ", null))
        assertEquals("oculto.txt", Compartilhar.nomeSeguro("..oculto.txt", null))   // sem ".." nem arquivo escondido
        assertEquals("x_y", Compartilhar.nomeSeguro("x\u0000y", null))
        val longo = Compartilhar.nomeSeguro("a".repeat(300) + ".mp4", null)
        assertEquals(200, longo.length); assertTrue(longo.endsWith(".mp4"))
    }

    /** O que o XML 1.0 não aceita a TV recusa (400, 02/12/2026): o celular troca por "_" antes de mandar. */
    @Test fun nomeSeguroForaDoXml() {
        assertEquals("a_b.mp4", Compartilhar.nomeSeguro("a\uFFFFb.mp4", null))
        assertEquals("a_b.mp4", Compartilhar.nomeSeguro("a\uFFFEb.mp4", null))
        assertEquals("meia_.txt", Compartilhar.nomeSeguro("meia\uD83C.txt", null))
        assertEquals("_solta.txt", Compartilhar.nomeSeguro("\uDF89solta.txt", null))
        assertEquals("a_b.txt", Compartilhar.nomeSeguro("a\tb.txt", null))
        assertEquals("festa \uD83C\uDF89.jpg", Compartilhar.nomeSeguro("festa \uD83C\uDF89.jpg", null))   // emoji inteiro passa
        assertEquals("a\uFFFDb.jpg", Compartilhar.nomeSeguro("a\uFFFDb.jpg", null))
    }

    /** O corte nos 200 não parte um emoji ao meio (a metade alta sozinha no fim a TV recusaria). */
    @Test fun nomeSeguroCorteNaoPartePar() {
        val emoji = "\uD83C\uDF89"
        // sem extensão: o 200º Char seria a metade alta do emoji
        val semExt = Compartilhar.nomeSeguro("a".repeat(199) + emoji + "b".repeat(50), null)
        assertEquals("a".repeat(199), semExt)
        // com extensão: corte em 199 - 3 = 196 cai no meio do emoji
        val comExt = Compartilhar.nomeSeguro("a".repeat(195) + emoji + "b".repeat(50) + ".mp4", null)
        assertEquals("a".repeat(195) + ".mp4", comExt)
        for (n in listOf(semExt, comExt)) {
            assertTrue(n.length <= 200)
            assertTrue(n.codePoints().noneMatch { it in 0xD800..0xDFFF })
        }
        // emoji que cabe inteiro fica
        val cabe = Compartilhar.nomeSeguro("a".repeat(194) + emoji + "b".repeat(50) + ".mp4", null)
        assertEquals("a".repeat(194) + emoji + ".mp4", cabe)
    }

    @Test fun nomeLivreNaoApagaOQueJaEsta() {
        assertEquals("foto.jpg", Compartilhar.nomeLivre("foto.jpg", setOf("outra.jpg")))
        assertEquals("foto (2).jpg", Compartilhar.nomeLivre("foto.jpg", setOf("foto.jpg")))
        assertEquals("foto (3).jpg", Compartilhar.nomeLivre("foto.jpg", setOf("foto.jpg", "foto (2).jpg")))
        assertEquals("LEIA (2)", Compartilhar.nomeLivre("LEIA", setOf("LEIA")))
    }

    @Test fun fotoReduzidaA960() {
        assertEquals(960 to 540, Compartilhar.reduzido(3840, 2160))
        assertEquals(720 to 960, Compartilhar.reduzido(3000, 4000))
        assertEquals(800 to 600, Compartilhar.reduzido(800, 600))   // pequena fica como está
        assertEquals(1, Compartilhar.amostra(1200, 900))
        assertEquals(8, Compartilhar.amostra(8000, 6000))   // lê 1000 px, depois reduz para 960
        assertTrue(8000 / Compartilhar.amostra(8000, 6000) >= 960)
    }

    @Test fun nomeLivreDeNomeNoTetoContinuaCabendoNaTv() {
        val longo = Compartilhar.nomeSeguro("a".repeat(300) + ".jpg", null)
        assertEquals(200, longo.length)
        val novo = Compartilhar.nomeLivre(longo, setOf(longo))
        assertTrue("passou de 200 letras: ${novo.length}", novo.length <= 200)
        assertTrue(novo.endsWith(" (2).jpg"))
        assertEquals(longo, Compartilhar.nomeLivre(longo, emptySet()))
    }
}
