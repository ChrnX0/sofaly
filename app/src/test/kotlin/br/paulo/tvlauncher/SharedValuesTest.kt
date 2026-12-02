package br.paulo.tvlauncher

import br.paulo.tvlauncher.observer.Placar
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Valores que saíram de um arquivo que outra frente está mexendo (PlacarActivity) e ganharam uma cópia num módulo
 * (refatoração G, 02/12/2026): a medida da limpeza (:system) já usa a cópia. Quando o arquivo for liberado, ele aponta
 * para a cópia e a linha daqui sai.
 */
class SharedValuesTest {
    @Test fun placarEMedidaDaLimpezaUsamOMesmoSeparador() {
        assertEquals(PlacarActivity.decimal(), Placar.decimal())
    }
}
