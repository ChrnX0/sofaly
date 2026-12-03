package br.paulo.tvlauncher

import br.paulo.tvlauncher.panel.PainelControle
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Botão Dormir do celular ("apagar") com o aviso "a TV vai desligar" na tela (caça de defeitos, 02/12/2026): antes a tecla
 * só cancelava o aviso e a TV ficava ligada mais um intervalo inteiro. Agora Dormir fecha o aviso E apaga a TV; as outras
 * teclas continuam só cancelando o aviso, como o controle.
 */
class DormirComAvisoTest {
    @Test fun dormirNaoSoCancelaOAviso() {
        assertFalse(PainelControle.soCancelaAviso("apagar", avisoNaTela = true))
        for (k in listOf("ok", "voltar", "ligar", "volume+", "mudo", "inicio"))
            assertTrue(k, PainelControle.soCancelaAviso(k, avisoNaTela = true))
        for (k in listOf("apagar", "ok"))
            assertFalse("sem aviso a tecla segue normal", PainelControle.soCancelaAviso(k, avisoNaTela = false))
    }

    @Test fun teclaUsaARegra() {
        assertTrue(CodeSource.file("PainelControle.kt").readText().contains("if (soCancelaAviso(nome, cancelouAviso)) return null"))
        assertTrue("o celular manda \"apagar\" para dormir", PainelControle.TECLAS.containsKey("apagar"))
    }
}
