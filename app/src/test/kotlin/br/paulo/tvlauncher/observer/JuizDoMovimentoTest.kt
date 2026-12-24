package br.paulo.tvlauncher.observer

import android.content.Context
import br.paulo.tvlauncher.home.MovimentoAdaptativo
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * O juiz do movimento da HOME ([DesempenhoTv]) não pode rebaixar a TV por causa de uma medida nossa. Na Sala, as trocas em
 * rajada de 22/12/2026, com a marca ligada, deixaram a tela inicial no nível econômico por 7 dias.
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34])
class JuizDoMovimentoTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private var rebaixou = 0

    private fun campo(nome: String) = DesempenhoTv::class.java.getDeclaredField(nome).apply { isAccessible = true }

    @After fun limpar() {
        DesempenhoTv.aoPesado = null
        listOf("rodada", "lentos").forEach { campo(it).setInt(DesempenhoTv, 0) }
    }

    /** Uma rodada inteira de quadros muito lentos, como o sistema os entrega. */
    private fun rodadaPesada() {
        campo("contarDesde").setLong(DesempenhoTv, 0L)
        DesempenhoTv.aoPesado = { rebaixou++ }
        val julgar = DesempenhoTv::class.java.declaredMethods.first { it.name == "julgar" }.apply { isAccessible = true }
        check(julgar.parameterTypes.last() == Context::class.java)
        repeat(MovimentoAdaptativo.AMOSTRA) { julgar.invoke(DesempenhoTv, 500.0, 8_000, true, app) }
    }

    @Test fun lentidaoDeVerdadeRebaixa() {
        rodadaPesada()
        assertEquals(1, rebaixou)
    }

    @Test fun medidaEmAndamentoNaoRebaixa() {
        MeasureRunMark.set(app, 5)
        rodadaPesada()
        assertEquals("a medida não pode mudar o movimento da casa", 0, rebaixou)
        // A marca acabou e o relógio andou: a lentidão volta a valer.
        app.getSharedPreferences("measure_run", 0).edit().putLong("from", 1L).putLong("until", 2L).commit()
        rodadaPesada()
        assertEquals(1, rebaixou)
    }
}
