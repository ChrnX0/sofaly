package br.paulo.tvlauncher.observer

import android.app.Activity
import android.view.FrameMetrics
import android.view.Window
import br.paulo.tvlauncher.home.MovimentoAdaptativo
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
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
    private companion object { const val BASE_NS = 1_000_000_000_000L }

    private fun campo(nome: String) = DesempenhoTv::class.java.getDeclaredField(nome).apply { isAccessible = true }

    @After fun limpar() {
        DesempenhoTv.aoPesado = null
        listOf("rodada", "lentos").forEach { campo(it).setInt(DesempenhoTv, 0) }
        runCatching { campo("prontoNs").setLong(DesempenhoTv, 0L) }   // cada teste começa sem quadro anterior
    }

    /** Um quadro como o sistema o entrega à HOME: pedido em [pedidoMs] e pronto [duracaoMs] depois. */
    private fun quadro(pedidoMs: Long, duracaoMs: Long): FrameMetrics {
        val indice = Class.forName("android.view.FrameMetrics\$Index")
        fun em(nome: String) = indice.getDeclaredField(nome).apply { isAccessible = true }.getInt(null)
        val m = FrameMetrics::class.java.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
        val tempos = FrameMetrics::class.java.getDeclaredField("mTimingData").apply { isAccessible = true }.get(m) as LongArray
        val pedido = BASE_NS + pedidoMs * 1_000_000
        tempos[em("INTENDED_VSYNC")] = pedido
        tempos[em("VSYNC")] = pedido
        tempos[em("FRAME_DEADLINE")] = pedido + 16_000_000
        tempos[em("FRAME_COMPLETED")] = pedido + duracaoMs * 1_000_000
        return m
    }

    /** Os quadros chegam pelo mesmo ouvinte que a HOME registra. */
    private fun quadros(n: Int, cadaMs: Long, duracaoMs: Long) {
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        DesempenhoTv.ligar(a)
        val ouvinte = campo("ouvinte").get(DesempenhoTv) as Window.OnFrameMetricsAvailableListener
        campo("contarDesde").setLong(DesempenhoTv, 0L)
        DesempenhoTv.aoPesado = { rebaixou++ }
        repeat(n) { ouvinte.onFrameMetricsAvailable(a.window, quadro(it * cadaMs, duracaoMs), 0) }
        DesempenhoTv.desligar(a)
    }

    /** Uma rodada inteira de quadros muito lentos: meio segundo cada, um depois do outro. */
    private fun rodadaPesada() = quadros(MovimentoAdaptativo.AMOSTRA, cadaMs = 500, duracaoMs = 500)

    /**
     * Sala, v515535, 25/12/2026: depois de fechar um menu, a descrição que rola seguia a 60 quadros por segundo exatos, mas
     * cada quadro passava uma batida a mais na fila (40 ms do pedido à tela). Todos contavam como lentos.
     */
    @Test fun ritmoCertoComFilaCheiaNaoRebaixa() {
        quadros(MovimentoAdaptativo.AMOSTRA, cadaMs = 17, duracaoMs = 40)
        assertEquals("nenhuma imagem atrasou: o movimento fica como está", 0, rebaixou)
    }

    /** A imagem trocando só a cada 40 ms (25 por segundo) é lentidão de verdade, com fila ou sem fila. */
    @Test fun ritmoLentoRebaixaMesmoComFila() {
        quadros(MovimentoAdaptativo.AMOSTRA, cadaMs = 40, duracaoMs = 80)
        assertEquals(1, rebaixou)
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
