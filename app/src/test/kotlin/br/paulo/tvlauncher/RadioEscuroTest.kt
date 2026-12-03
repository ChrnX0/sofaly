package br.paulo.tvlauncher

import br.paulo.tvlauncher.listen.SleepNoise
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * O véu escuro da Rádio (caça r31): sem tecla por 3 min tocando, a tela escurece. O tique de 1 min do timer do ruído para
 * dormir e a música nova da rádio só redesenham; se recomeçassem a contagem, o véu nunca entrava e a tela ficava acesa a
 * noite toda.
 */
class RadioEscuroTest {
    private fun chave(radio: String? = null, musica: String = "", pausado: Boolean = false, ruido: Any? = null, minutos: Int? = null) =
        RadioActivity.chaveTela(radio, musica, pausado, false, 0, ruido, minutos)

    @Test fun tiqueDoTimerDoRuidoNaoRecomecaAContagem() {
        val antes = chave(ruido = SleepNoise.Cor.MARROM, minutos = 30)
        val depois = chave(ruido = SleepNoise.Cor.MARROM, minutos = 29)
        assertTrue("a tela redesenha (o texto do timer mudou)", antes != depois)
        assertFalse("mas a contagem do véu segue", RadioActivity.reiniciaEscuro(antes, depois))
    }

    @Test fun musicaNovaDaRadioNaoRecomecaAContagem() {
        assertFalse(RadioActivity.reiniciaEscuro(chave(radio = "r1", musica = "Hey Jude"), chave(radio = "r1", musica = "Let It Be")))
    }

    @Test fun somQueMudaRecomeca() {
        assertTrue("começou a tocar", RadioActivity.reiniciaEscuro(null, chave(radio = "r1")))
        assertTrue("outra rádio", RadioActivity.reiniciaEscuro(chave(radio = "r1"), chave(radio = "r2")))
        assertTrue("pausou", RadioActivity.reiniciaEscuro(chave(radio = "r1"), chave(radio = "r1", pausado = true)))
        assertTrue("parou", RadioActivity.reiniciaEscuro(chave(radio = "r1"), chave()))
        assertTrue("trocou rádio por ruído", RadioActivity.reiniciaEscuro(chave(radio = "r1"), chave(ruido = SleepNoise.Cor.MARROM, minutos = 30)))
    }
}
