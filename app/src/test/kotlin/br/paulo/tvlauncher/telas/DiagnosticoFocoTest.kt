package br.paulo.tvlauncher.telas

import android.app.Activity
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.DiagnosticoActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Diagnóstico refeito (troca de idioma/tema, processo morto) devolve o foco à linha onde a pessoa estava, mesmo que
 * ela só chegue depois, de uma thread de fundo: quem devolve é o FocusMemory, que espera a linha virar focável
 * (09/12/2026: o TodaTelaEstadoTest falhava conforme a corrida, com o foco no "Verificar de novo"; era o teste que
 * olhava antes de a linha chegar).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class DiagnosticoFocoTest {
    private fun esperar(ms: Long) = ShadowLooper.idleMainLooper(ms, TimeUnit.MILLISECONDS)

    private fun titulo(a: Activity): String =
        (a.currentFocus as? TextView)?.text?.toString()?.substringBefore('\n')?.trim().orEmpty()

    /**
     * Espera em tempo REAL (até 20 s) a linha do Wi-Fi virar ação, sem andar o relógio falso: ela vem de uma thread de
     * fundo, que no CI cheio demora. Andar o relógio enquanto espera gastava as 30 tentativas (3 s falsos) do
     * FocusMemory antes de a linha chegar, e o foco ficava no "Verificar de novo" (falhou assim no CI do #1740, 09/12).
     */
    private fun linhaWifi(a: Activity): View? {
        val fim = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
        while (true) {
            ShadowLooper.idleMainLooper()   // roda o que a thread de fundo postou, sem adiantar o relógio
            val lista = ArrayList<View>()
            a.window.decorView.findViewsWithText(lista, "Wi-Fi", View.FIND_VIEWS_WITH_TEXT)
            lista.firstOrNull { it.isFocusable }?.let { return it }
            if (System.nanoTime() > fim) return null
            Thread.sleep(10)
        }
    }

    /** Com a linha já na tela, anda o relógio em passos do FocusMemory (100 ms) até o foco chegar nela (máx. 2 s falsos). */
    private fun voltarPara(c: org.robolectric.android.controller.ActivityController<DiagnosticoActivity>, linha: String) {
        assertNotNull("a linha do Wi-Fi não chegou", linhaWifi(c.get()))
        repeat(20) { if (titulo(c.get()) != linha) esperar(100) }
    }

    @Test fun recriarDevolveOFocoALinhaQueChegaDepois() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        val c = Robolectric.buildActivity(DiagnosticoActivity::class.java).setup()
        val wifi = linhaWifi(c.get())
        assertNotNull("a linha do Wi-Fi não virou ação", wifi)
        wifi!!.requestFocus()
        val antes = titulo(c.get())
        c.recreate()
        // Logo depois de refeita, o foco está no "Verificar de novo"; a linha do Wi-Fi chega da thread de fundo.
        voltarPara(c, antes)
        assertEquals(antes, titulo(c.get()))

        // Processo morto, com as verificações atrasadas (como no CI cheio): a tela volta antes da linha do Wi-Fi, o foco
        // começa no "Verificar de novo" e tem de ir para a linha quando ela chega.
        val salvo = Bundle()
        c.pause(); c.saveInstanceState(salvo); c.stop(); c.destroy()
        val c2 = Robolectric.buildActivity(DiagnosticoActivity::class.java)
        val porta = CountDownLatch(1)
        val atrasado = Executors.newFixedThreadPool(4)
        repeat(4) { atrasado.execute { porta.await() } }   // ocupa as 4 threads até a porta abrir
        DiagnosticoActivity::class.java.getDeclaredField("trabalho").apply { isAccessible = true }.set(c2.get(), atrasado)
        c2.create(salvo).start().restoreInstanceState(salvo).postCreate(salvo).resume().visible()
        esperar(300)
        val refazer = c2.get().getString(br.paulo.tvlauncher.resources.R.string.diag_refazer)
        assertEquals(refazer, titulo(c2.get()))
        porta.countDown()
        voltarPara(c2, antes)
        assertEquals(antes, titulo(c2.get()))
        c2.pause().stop().destroy()
    }
}
