package br.paulo.tvlauncher

import br.paulo.tvlauncher.observer.ErrosFiltrados
import br.paulo.tvlauncher.observer.RegistroErros
import br.paulo.tvlauncher.observer.ScreenTrail
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A trilha de telas que vai junto no arquivo de cada queda (29/11/2026). */
class ScreenTrailTest {
    @Test fun trilhaCurtaEmOrdem() {
        ScreenTrail.limpar()
        ScreenTrail.marcar("resumed", "MainActivity", agora = 1_000)
        ScreenTrail.marcar("recreate", "ExtrasActivity", agora = 4_700)
        assertEquals("MainActivity resumed -4000; ExtrasActivity recreate -300", ScreenTrail.texto(agora = 5_000))
        repeat(ScreenTrail.MAX + 5) { ScreenTrail.marcar("paused", "X$it", agora = 6_000L + it) }
        assertEquals("guarda só as últimas", ScreenTrail.MAX, ScreenTrail.texto(agora = 7_000).split("; ").size)
        assertFalse("as mais velhas saem", "MainActivity" in ScreenTrail.texto(agora = 7_000))
        ScreenTrail.limpar()
    }

    @Test fun telaDestruidaPresaAparecePassadosDezMinutos() {
        ScreenTrail.limparDestruidas()
        val presa = StringBuilder("tela")   // referência forte: simula a tela que algo ainda segura
        ScreenTrail.destruida(presa, agora = 1_000)
        assertTrue("recém destruída ainda não conta", ScreenTrail.presas(agora = 2_000).isEmpty())
        assertEquals(mapOf("StringBuilder" to 1), ScreenTrail.presas(agora = 1_000 + ScreenTrail.IDADE_MIN_MS))
        repeat(ScreenTrail.MAX_DESTRUIDAS + 10) { ScreenTrail.destruida(presa, agora = 2_000) }
        assertEquals("guarda só as últimas", ScreenTrail.MAX_DESTRUIDAS, ScreenTrail.presas(agora = 9_999_999).values.sum())
        ScreenTrail.limparDestruidas()
    }

    @Test fun nomeSoComLetrasENumeros() {
        assertEquals("MainActivity", ScreenTrail.limpo("Main.Activity/../"))
        assertEquals("Sala192168150", ScreenTrail.limpo("Sala 192.168.1.50"))
    }

    @Test fun trilhaChegaAoMcpSemDadoPessoal() {
        val texto = RegistroErros.montarTexto(0L, "1.0 (478814)", "Android 14 · Sala", "main", IllegalArgumentException("x"),
            "MainActivity resumed -5200; ConfigLauncherActivity recreate -300")
        assertTrue(texto.lines().any { it == "Telas: MainActivity resumed -5200; ConfigLauncherActivity recreate -300" })
        val f = ErrosFiltrados.filtrar(texto)
        assertEquals("MainActivity resumed -5200; ConfigLauncherActivity recreate -300", f.telas)
        assertTrue("telas" in f.json().toString())
        // uma linha "Telas:" com algo que não é nome de classe (ponto, barra) não passa
        assertNull(ErrosFiltrados.filtrar("Telas: Sala 192.168.1.50/foto").telas)
        // sem trilha, o arquivo fica como antes
        assertFalse(RegistroErros.montarTexto(0L, "1.0 (1)", "a", "main", RuntimeException()).contains("Telas:"))
    }
}
