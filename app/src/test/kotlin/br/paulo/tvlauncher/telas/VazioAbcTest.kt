package br.paulo.tvlauncher.telas

import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.AlarmesActivity
import br.paulo.tvlauncher.alarm.Despertador
import java.util.concurrent.TimeUnit
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

/** Descartável: fotos da tela Alarmes com as variantes A, B e C (vazio e com 3 alarmes). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "en-w960dp-h540dp-land-television-xhdpi")
class VazioAbcTest {
    @Test fun fotos() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        val app = RuntimeEnvironment.getApplication()
        for (v in listOf(' ', 'A', 'B', 'C')) for (cheio in listOf(true, false)) {
            AlarmesActivity.variante = v
            Despertador.listar(app).forEach { Despertador.apagar(app, it.id) }
            if (cheio) {
                Despertador.salvar(app, Despertador.Alarme(0, 6, 30, 0b0111110, "Remédio", true))
                Despertador.salvar(app, Despertador.Alarme(0, 9, 0, 0b1000001, "", false))
                Despertador.salvar(app, Despertador.Alarme(0, 21, 15, 0, "", true, som = 1, rampa = 60))
            }
            val a = Robolectric.buildActivity(AlarmesActivity::class.java).setup().get()
            ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS)
            MedirTela.medir(a, "vazio", "vazio-" + (if (cheio) "com3" else "vazio") + "-" + (if (v == ' ') "atual" else v.toString()), 16f, cartao = false)
        }
        AlarmesActivity.variante = ' '
    }
}
