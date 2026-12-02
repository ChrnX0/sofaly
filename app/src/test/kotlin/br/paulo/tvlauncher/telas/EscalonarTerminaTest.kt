package br.paulo.tvlauncher.telas

import android.app.Activity
import android.widget.LinearLayout
import android.widget.TextView
import br.paulo.tvlauncher.settings.SidePanel
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowLooper

/**
 * A entrada escalonada das linhas ([SidePanel.escalonar]) sempre termina, também quando a aba muda no meio dela (caça
 * 02/12/2026). Antes era um AnimatorSet de ObjectAnimator: o ObjectAnimator guarda a linha por referência fraca, a
 * troca de aba tirava a linha, o coletor a levava, o filho se cancelava e o conjunto esperava por ele para sempre,
 * pedindo um quadro a cada vsync (o teste de telas travou 21 min em ConfigAbaPedidaTest). Aqui o quadro anda à mão
 * (coreógrafo pausado), então a versão errada falha em vez de travar. Só roda com -Ptelas.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class EscalonarTerminaTest {
    @Test fun linhasTiradasNoMeioNaoPrendemAAnimacao() {
        ShadowChoreographer.setPaused(true)
        try {
            val a = Robolectric.buildActivity(Activity::class.java).setup().get()
            val caixa = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
            a.setContentView(caixa)
            repeat(6) { caixa.addView(TextView(a).apply { text = "linha $it" }) }
            SidePanel.escalonar(a, caixa)
            avancar(60)                 // a entrada começou
            caixa.removeAllViews()      // trocou de aba: as linhas saem e ninguém mais as guarda
            repeat(3) { System.gc(); System.runFinalization() }
            avancar(2_000)              // bem depois do fim (6 x 40 ms de atraso + 250 ms)
            assertEquals("animações ainda vivas depois da entrada", 0, animacoesVivas())
            a.finish()
        } finally {
            ShadowChoreographer.setPaused(false)
        }
    }

    private fun avancar(ms: Long) {
        var t = 0L
        while (t < ms) { ShadowLooper.idleMainLooper(16, java.util.concurrent.TimeUnit.MILLISECONDS); t += 16 }
    }

    private fun animacoesVivas(): Int {
        val h = Class.forName("android.animation.AnimationHandler").getMethod("getInstance").invoke(null)
        val f = h.javaClass.getDeclaredField("mAnimationCallbacks").apply { isAccessible = true }
        return (f.get(h) as List<*>).count { it != null }
    }
}
