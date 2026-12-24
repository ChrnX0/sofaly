package br.paulo.tvlauncher

import br.paulo.tvlauncher.KeptNotices.Item
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A fila dos avisos que esperam a tela acender (24/12/2026). */
class KeptNoticesTest {
    private fun aviso(n: Int, visto: String? = null) = Item("Aviso $n", "texto", 30, false, n.toLong(), visto)

    @Test fun semLugarSaiOComumMaisAntigoEORecadoDaFamiliaFica() {
        var l = listOf(aviso(0, visto = "ana"))
        for (n in 1..KeptNotices.MAX + 2) l = KeptNotices.add(l, aviso(n))
        assertEquals(KeptNotices.MAX, l.size)
        assertEquals("ana", l.first().seenId)
        assertEquals("Aviso ${KeptNotices.MAX + 2}", l.last().title)
        assertTrue(l.none { it.title == "Aviso 1" })
        var familia = emptyList<Item>()
        for (n in 1..KeptNotices.MAX + 1) familia = KeptNotices.add(familia, aviso(n, visto = "$n"))
        assertEquals("só recados: sai o mais antigo", (2..KeptNotices.MAX + 1).map { "$it" }, familia.map { it.seenId })
    }

    @Test fun avisoRepetidoFicaUmaVezComAHoraNova() {
        val l = KeptNotices.add(listOf(aviso(1), aviso(2)), aviso(1).copy(at = 9))
        assertEquals(listOf(2L, 9L), l.map { it.at })
    }

    @Test fun idaEVoltaEListaEstragada() {
        val l = listOf(aviso(1), aviso(2, visto = "x").copy(sound = true, text = "\"aspas\"\nlinha"))
        assertEquals(l, KeptNotices.read(KeptNotices.write(l)))
        assertEquals(emptyList<Item>(), KeptNotices.read("{{"))
        assertEquals(emptyList<Item>(), KeptNotices.read(null))
    }
}
