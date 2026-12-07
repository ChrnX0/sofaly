package br.paulo.tvlauncher

import android.app.Activity
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import br.paulo.tvlauncher.home.HomeDimRule
import br.paulo.tvlauncher.home.HomeDimmer
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import java.time.Duration

/**
 * "Descansar a tela" e o Voltar duplo são pedidos explícitos (coordenador, 04/12/2026): no modo "Descanso de tela", sem
 * shell para chamar o do Android, abrem o descanso novo (a home que escurece, o mesmo do tempo 1) em vez do modo
 * ambiente da cruz, que saiu. A 1ª tecla acorda, e depois disso o tique para: o modo continua sendo o do Android.
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34])
class DescansoPedidoTest {
    private fun montar(): Pair<HomeDimmer, View> {
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        val tela = FrameLayout(a)
        val fundo = View(a)
        val elemento = View(a)
        tela.addView(fundo); tela.addView(elemento)
        a.setContentView(tela)
        HomeDimmer.set(a, dim = false)   // modo "Descanso de tela"
        return HomeDimmer(a, fundo = { fundo }, relogio = { View(a) }, inicioMs = { 60_000L }) to elemento
    }

    private fun andar(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    @Test fun semPedidoForcadoOModoDescansoDeTelaNaoEscurece() {
        val (d, _) = montar()
        assertFalse(d.descansarAgora())
        assertFalse(d.ativo)
    }

    @Test fun pedidoForcadoAbreODescansoNovoNaHora() {
        val (d, elemento) = montar()
        assertTrue(d.descansarAgora(forcar = true))
        assertTrue(d.ativo)
        andar(2_000)
        assertTrue("os elementos da home somem", elemento.alpha == 0f)
        andar(HomeDimRule.TICK_MS * 3)
        assertTrue("o tique segue enquanto o pedido dura", d.ativo)
    }

    @Test fun aPrimeiraTeclaAcordaEOTiqueParaDepois() {
        val (d, elemento) = montar()
        d.descansarAgora(forcar = true)
        assertTrue(d.key(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)))
        assertFalse(d.ativo)
        andar(HomeDimRule.TICK_MS * 20)   // bem mais que o tempo 1: no modo do Android ela não volta a escurecer sozinha
        assertFalse(d.ativo)
        assertTrue(elemento.alpha == 1f)
    }
}
