package br.paulo.tvlauncher

import br.paulo.tvlauncher.player.PlayerArmazem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * Fecha a lacuna da issue #1597: quando o título traz marca de idioma após o ano ("Bass ex Machina 2026 [L]",
 * "Oppenheimer 2023 DUB"), [Vod.nomeTela] sem [Idioma.semMarca] deixava o ano duplicado ao lado de "2026 · ★ 7,0".
 */
class TituloSemAnoComMarcaTest {
    @Test fun fichaSemAnoNoTituloTiraAnoMesmoComMarcaDeIdioma() {
        assertEquals(
            "Bass ex Machina",
            PlayerArmazem.fichaSemAnoNoTitulo(PlayerArmazem.FichaHome("Bass ex Machina 2026 [L]", ano = 2026)).titulo
        )
        assertEquals(
            "Oppenheimer",
            PlayerArmazem.fichaSemAnoNoTitulo(PlayerArmazem.FichaHome("Oppenheimer 2023 DUB", ano = 2023)).titulo
        )
    }

    @Test fun telasDeFilmesESeriesPassamIdiomaSemMarcaAntesDeNomeTela() {
        val semMarca = Regex("""Vod\.nomeTela\(\s*(f|s|o)\.nome\b""")
        for (arquivo in listOf("FilmesFicha.kt", "SeriesDetail.kt", "SeriesPlayback.kt")) {
            val texto = CodeSource.file(arquivo).readText()
            assertFalse("$arquivo ainda chama Vod.nomeTela(...) sem Idioma.semMarca()", semMarca.containsMatchIn(texto))
        }
    }
}
