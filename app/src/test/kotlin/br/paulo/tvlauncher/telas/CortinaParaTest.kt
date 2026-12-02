package br.paulo.tvlauncher.telas

import android.app.Activity
import android.widget.FrameLayout
import br.paulo.tvlauncher.player.CortinaVideo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/**
 * A linha que corre na cortina do player (repete sem fim) para quando a cortina sai da tela sem [CortinaVideo.tirar]
 * (VOLTAR durante o carregamento). Antes seguia pedindo quadro a cada vsync até o coletor levar a cortina (caça
 * 02/12/2026). Coreógrafo pausado: o quadro anda à mão, então a versão errada falha em vez de travar. Só com -Ptelas.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class CortinaParaTest {
    @Test fun cortinaTiradaDaTelaParaALinhaQueCorre() {
        ShadowChoreographer.setPaused(true)
        try {
            val a = Robolectric.buildActivity(Activity::class.java).setup().get()
            val raiz = FrameLayout(a)
            a.setContentView(raiz)
            val cortina = CortinaVideo.montar(a, null, null, "Filme")
            raiz.addView(cortina)
            avancar(100)
            assertTrue("a linha corre enquanto a cortina está na tela", animacoesVivas() > 0)
            raiz.removeView(cortina)   // o player fechou sem tirar a cortina
            avancar(100)
            assertEquals("animações vivas depois que a cortina saiu", 0, animacoesVivas())
            a.finish()
        } finally {
            ShadowChoreographer.setPaused(false)
        }
    }

    private fun avancar(ms: Long) {
        var t = 0L
        while (t < ms) { ShadowLooper.idleMainLooper(16, TimeUnit.MILLISECONDS); t += 16 }
    }

    private fun animacoesVivas(): Int {
        val h = Class.forName("android.animation.AnimationHandler").getMethod("getInstance").invoke(null)
        val f = h.javaClass.getDeclaredField("mAnimationCallbacks").apply { isAccessible = true }
        return (f.get(h) as List<*>).count { it != null }
    }
}
