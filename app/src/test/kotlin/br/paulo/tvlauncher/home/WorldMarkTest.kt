package br.paulo.tvlauncher.home

import br.paulo.tvlauncher.CodeSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A cor do mundo no título das telas internas (WorldMark, 11/12/2026, vieses #2(b) opção A). */
class WorldMarkTest {
    @Test fun cadaTelaLevaOIconeQueALevaNaHome() {
        assertEquals(IconeCruz.Tipo.RADIO, WorldMark.iconeDaTela("RadioActivity"))
        assertEquals(IconeCruz.Tipo.FILMES, WorldMark.iconeDaTela("FilmesActivity"))
        assertEquals(IconeCruz.Tipo.JOGOS, WorldMark.iconeDaTela("JogosActivity"))
        assertEquals(IconeCruz.Tipo.PODCASTS, WorldMark.iconeDaTela("PodcastPlayerActivity"))
    }

    @Test fun telaDoMundoSemIconeProprioUsaOIconeDoMundo() {
        assertEquals(WorldMark.categoria(World.ofScreen("GravacoesActivity")), WorldMark.iconeDaTela("GravacoesActivity"))
        assertEquals(IconeCruz.Tipo.ASSISTIR, WorldMark.iconeDaTela("GravacoesActivity"))
    }

    @Test fun telaNeutraFicaSemMarca() {
        assertNull(WorldMark.iconeDaTela("ConfiguracoesActivity"))
        assertNull(WorldMark.iconeDaTela("CasaActivity"))
        assertNull(WorldMark.categoria(World.NEUTRAL))
    }

    /** Os três jeitos de montar título de tela interna passam pela marca; um quarto jeito novo precisa entrar aqui. */
    @Test fun osTresConstrutoresDeTituloMarcamOMundo() {
        for (f in listOf("StyleScreen.kt", "ColunaCategorias.kt", "CruzOuvir.kt"))
            assertTrue("$f não chama WorldMark.marcar", CodeSource.file(f).readText().contains("WorldMark.marcar("))
    }
}
