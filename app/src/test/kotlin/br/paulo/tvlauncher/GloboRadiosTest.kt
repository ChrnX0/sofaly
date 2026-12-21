package br.paulo.tvlauncher

import br.paulo.tvlauncher.listen.GloboLogica
import br.paulo.tvlauncher.listen.Radios
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A conta do globo das rádios: projeção, distância, mira e onde começar. */
class GloboRadiosTest {
    private fun r(id: String, pais: String, lat: Double, lon: Double) = Radios.Radio(id, id, "http://x/$id", pais, lat = lat, lon = lon)

    @Test fun projecao() {
        val c = GloboLogica.projetar(10.0, 20.0, 10.0, 20.0)
        assertEquals(0.0, c.x, 1e-9); assertEquals(0.0, c.y, 1e-9); assertEquals(1.0, c.frente, 1e-9)
        assertTrue(GloboLogica.projetar(0.0, 180.0, 0.0, 0.0).frente < 0)   // o outro lado do mundo não aparece
        assertTrue(GloboLogica.projetar(0.0, 90.0, 0.0, 0.0).x > 0.99)      // a leste fica à direita
    }

    @Test fun miraEDistancia() {
        assertEquals(90.0, GloboLogica.distancia(0.0, 0.0, 0.0, 90.0), 1e-6)
        val l = listOf(r("sp", "BR", -23.5, -46.6), r("rio", "BR", -22.9, -43.2), r("lis", "PT", 38.7, -9.1))
        assertEquals("rio", GloboLogica.maisPerto(l, -22.0, -43.0)?.id)
        assertNull(GloboLogica.maisPerto(l, -30.0, -20.0))   // no meio do Atlântico
        assertEquals(-22.9 to -43.2, GloboLogica.centroDoPais(l, "br"))   // a mediana (2 rádios: a de cima)
        assertEquals(0.0 to 0.0, GloboLogica.centroDoPais(l, "JP"))
        assertEquals(-170.0, GloboLogica.longitude(190.0), 1e-9)
    }

    @Test fun lugarComUmaCoordenadaSoNaoValeNada() {
        val (a, b) = Radios.lugarOuNaN(10.0, null)
        assertTrue(a.isNaN() && b.isNaN())
        val (c, d) = Radios.lugarOuNaN(10.0, 200.0)
        assertTrue(c.isNaN() && d.isNaN())
        assertEquals(10.0 to 20.0, Radios.lugarOuNaN(10.0, 20.0))
    }

    @Test fun radioSemLongitudeNaoEntraNaMira() {
        val sem = Radios.Radio("x", "x", "http://x/x", "BR", lat = -22.9, lon = Double.NaN)
        assertNull(GloboLogica.maisPerto(listOf(sem), -22.9, -43.0))
        assertEquals(0.0 to 0.0, GloboLogica.centroDoPais(listOf(sem), "BR"))
    }

    @Test fun miraPulaRadioSemLugarEBateNoLimite() {
        val sem = Radios.Radio("x", "x", "http://x/x", "BR", lat = Double.NaN, lon = Double.NaN)
        val a = r("a", "BR", 0.0, 5.0)   // 5 graus da mira
        assertEquals("a", GloboLogica.maisPerto(listOf(sem, a), 0.0, 0.0)?.id)
        assertEquals("a", GloboLogica.maisPerto(listOf(a, sem), 0.0, 0.0, maxGraus = 5.0)?.id)   // no limite ainda vale
        assertNull(GloboLogica.maisPerto(listOf(a), 0.0, 0.0, maxGraus = 4.9))
        assertNull(GloboLogica.maisPerto(emptyList(), 0.0, 0.0))
    }
}
