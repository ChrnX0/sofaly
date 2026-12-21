package br.paulo.tvlauncher

import br.paulo.tvlauncher.player.Filme
import br.paulo.tvlauncher.player.ParaVer
import br.paulo.tvlauncher.player.Serie
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Cartão "Para ver" da HOME (#1583): qual título aparece e quantos esperam. Lógica pura, sem Android. */
class ParaVerTest {
    private fun f(id: String, nome: String) = Filme(id = id, fonteId = "a", nome = nome)
    private fun s(id: String, nome: String) = Serie(id = id, fonteId = "a", nome = nome)

    @Test fun semInteressesNaoHaCartao() {
        assertNull(ParaVer.escolher(listOf(f("1", "A")), listOf(s("1", "B")), emptyList(), emptyList()))
    }

    @Test fun ultimoFilmeMarcadoEATotalSomaFilmesESeries() {
        val r = ParaVer.escolher(listOf(f("1", "Um"), f("2", "Dois")), listOf(s("9", "Serie")),
            linkedSetOf("a:f1", "a:f2"), linkedSetOf("a:s9"))!!
        assertEquals(3, r.total); assertEquals("Dois", r.titulo); assertFalse(r.serie)
    }

    @Test fun semFilmeAbreSeries() {
        val r = ParaVer.escolher(emptyList(), listOf(s("1", "X"), s("2", "Y")), emptyList(), listOf("a:s1", "a:s2"))!!
        assertEquals(2, r.total); assertEquals("Y", r.titulo); assertTrue(r.serie)
    }

    @Test fun interesseForaDoCatalogoNaoConta() {
        assertNull(ParaVer.escolher(listOf(f("1", "A")), emptyList(), listOf("b:f7"), emptyList()))
    }

    @Test fun filmeJaComecadoSaiDaLista() {
        val r = ParaVer.escolher(listOf(f("1", "A"), f("2", "B")), emptyList(), listOf("a:f1", "a:f2"), emptyList(), setOf("a:f2"))!!
        assertEquals(1, r.total); assertEquals("A", r.titulo)
    }
}
