package br.paulo.tvlauncher

import br.paulo.tvlauncher.listen.Radios
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Esquerda/Direita na pílula da rádio (#1584): qual favorita vem a seguir. Lógica pura, sem Android. */
class RadiosVizinhaTest {
    private fun r(n: String) = Radios.Radio(id = n, nome = n, url = "https://x/$n")
    private val fav = listOf(r("A"), r("B"), r("C"))

    @Test fun direitaVaiParaProximaEDaAVolta() {
        assertEquals("B", Radios.vizinha(fav, "A", 1)?.nome)
        assertEquals("A", Radios.vizinha(fav, "C", 1)?.nome)
    }

    @Test fun esquerdaVaiParaAnteriorEDaAVolta() {
        assertEquals("A", Radios.vizinha(fav, "B", -1)?.nome)
        assertEquals("C", Radios.vizinha(fav, "A", -1)?.nome)
    }

    @Test fun nomeComEspacoECaixaDiferenteAindaAcha() {
        assertEquals("C", Radios.vizinha(fav, " b ", 1)?.nome)
    }

    @Test fun quemTocaForaDasFavoritasEntraPelaPontaCerta() {
        assertEquals("A", Radios.vizinha(fav, "Outra", 1)?.nome)
        assertEquals("C", Radios.vizinha(fav, "Outra", -1)?.nome)
        assertEquals("A", Radios.vizinha(fav, null, 1)?.nome)
    }

    @Test fun semFavoritasOuComUmaSoQueJaToca_nadaMuda() {
        assertNull(Radios.vizinha(emptyList(), "A", 1))
        assertNull(Radios.vizinha(listOf(r("A")), "A", 1))
        assertEquals("A", Radios.vizinha(listOf(r("A")), "Outra", 1)?.nome)
    }

    @Test fun teclaSoEhEngolidaParaANossaRadioComFocoNaPilula() {
        val src = CodeSource.file("HomeRadioKeys.kt").readText()
        assertTrue(src.contains("zapearRadio(event: KeyEvent)"))
        assertTrue(CodeSource.file("HomeKeys.kt").readText().contains("zapearRadio(event)"))
        assertTrue(src.contains("tipoNosso != \"radio\""))
        assertTrue(src.contains("tocando.pilula.hasFocus()"))
        assertTrue(src.contains("announceForAccessibility"))
    }
}
