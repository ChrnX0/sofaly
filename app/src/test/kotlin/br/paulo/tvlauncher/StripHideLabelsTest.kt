package br.paulo.tvlauncher

import br.paulo.tvlauncher.home.StripHome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** "Esconder nomes dos apps" (AT4K 1.4): desligado por padrão e refaz a barra quando muda (assinatura). */
class StripHideLabelsTest {
    @Test fun desligadoPorPadrao() {
        assertFalse(StripHome.DEFAULT.hideLabels)
    }

    @Test fun ligarMudaAAssinaturaParaABarraSerRefeita() {
        val ligado = StripHome.DEFAULT.copy(hideLabels = true)
        assertNotEquals(StripHome.DEFAULT.signature(), ligado.signature())
        assertEquals(StripHome.DEFAULT.signature(), StripHome.DEFAULT.copy(hideLabels = false).signature())
    }
}
