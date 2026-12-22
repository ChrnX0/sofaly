package br.paulo.tvlauncher

import android.provider.Settings
import br.paulo.tvlauncher.home.MovimentoAdaptativo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** O nível gravado com cada rodada de quadros é o que a HOME usa: "Remover animações" vale nos dois (revisão do #2369). */
@RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34])
@org.robolectric.annotation.ConscryptMode(org.robolectric.annotation.ConscryptMode.Mode.OFF)
class MovimentoNaTvTest {
    private val app = org.robolectric.RuntimeEnvironment.getApplication()
    private fun escala(v: Float) = Settings.Global.putFloat(app.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, v)

    @Test fun removerAnimacoesDaParado() {
        MovimentoAdaptativo.comando(app, "completo")
        escala(1f)
        assertEquals(MovimentoAdaptativo.Nivel.COMPLETO, MovimentoAdaptativo.naTv(app))
        escala(0f)
        assertEquals(MovimentoAdaptativo.Nivel.PARADO, MovimentoAdaptativo.naTv(app))
    }

    @Test fun aRodadaGravaONivelDeVerdade() {
        val src = CodeSource.file("DesempenhoTv.kt").readText()
        assertTrue(src.contains("motion = MovimentoAdaptativo.naTv(app).name"))
        assertFalse(src.contains("MovimentoAdaptativo.atual("))
    }
}
