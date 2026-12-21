package br.paulo.tvlauncher

import br.paulo.tvlauncher.family.CuidarDeLonge
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A confirmação de um pedido da IA (ConfirmarIaActivity) só vale com OK de aparelho de entrada real (09/12/2026).
 * A regra de "tecla de gente" é a de CuidarDeLonge; aqui se prova (1) a regra com os casos de injeção e (2) que a tela
 * só chega ao "sim" por um caminho guardado por ela, sem ramo por sabor (Play/fora).
 */
class ConfirmarIaTeclaFisicaTest {
    private val virtual = -1
    private val hdmi = 0x02000001

    @Test fun controleDeVerdadePassa() {
        assertTrue(CuidarDeLonge.teclaDeGente(5, 0x101, virtual, hdmi))
        assertTrue(CuidarDeLonge.aparelhoDeAntes(5, setOf(1, 5)))
    }

    @Test fun adbShellEAcessibilidadeNaoPassam() {
        // `input keyevent`: aparelho virtual (-1) sem fonte HDMI. Clique de acessibilidade nem tem KeyEvent (flag fica falsa).
        assertFalse(CuidarDeLonge.teclaDeGente(virtual, 0x101, virtual, hdmi))
        assertFalse(CuidarDeLonge.teclaDeGente(0, 0, virtual, hdmi))
    }

    @Test fun aparelhoCriadoDepoisDeAbrirNaoPassa() {
        assertFalse(CuidarDeLonge.aparelhoDeAntes(9, setOf(1, 5)))
        assertFalse(CuidarDeLonge.aparelhoDeAntes(9, null))
    }

    @Test fun noCodigoSoConfirmaPorOkFisico() {
        val src = CodeSource.file("ConfirmarIaActivity.kt").readText()
        assertTrue(src.contains("controle.okFisico(e)"))
        // Nenhum botão chama responder(true) direto: o "sim" passa só por confirmar(), que exige okFisicoAgora.
        assertFalse(Regex("""responder\(true\)\s*\}""").containsMatchIn(src))
        assertTrue(src.contains("if (okFisicoAgora) responder(true)"))
        assertFalse("sem ramo por sabor", src.contains("BuildConfig.PLAY"))
    }
}
