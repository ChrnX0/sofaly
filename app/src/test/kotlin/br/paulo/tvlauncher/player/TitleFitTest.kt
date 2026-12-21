package br.paulo.tvlauncher.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** O título da coluna (Filmes/Séries/TV) encolhe letra e azulejo juntos antes de cortar (vieses, 15/12/2026). */
class TitleFitTest {
    @Test fun cabendoNaoEncolhe() {
        assertEquals(1f, TitleFit.escala(livre = 300f, texto = 150f, icone = 67f, vao = 24f), 0f)
    }

    /** O caso das fotos de CI: ~200 px livres a 2x, "Movies" ~190 px, azulejo 67 px, vão 24 px. Antes: "Mov…". */
    @Test fun moviesComAzulejoPassaACaber() {
        val livre = 200f; val texto = 190f; val icone = 67f; val vao = 24f
        val s = TitleFit.escala(livre, texto, icone, vao)
        assertTrue("escala $s", s in TitleFit.PISO..1f)
        assertTrue("ainda não cabe com $s", texto * s + icone * s + vao <= livre)
    }

    @Test fun nomeCompridoDemaisParaNoPiso() {
        assertEquals(TitleFit.PISO, TitleFit.escala(livre = 100f, texto = 600f, icone = 67f, vao = 24f), 0f)
    }

    @Test fun semAzulejoOVaoNaoConta() {
        val s = TitleFit.escala(livre = 100f, texto = 120f, icone = 0f, vao = 24f)
        assertTrue(120f * s <= 100f)
        assertTrue("encolheu demais: $s", s > 0.8f)
    }

    @Test fun medidaInvalidaNaoMexe() {
        assertEquals(1f, TitleFit.escala(0f, 100f, 10f, 5f), 0f)
        assertEquals(1f, TitleFit.escala(100f, 0f, 10f, 5f), 0f)
    }
}
