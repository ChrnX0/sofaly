package br.paulo.tvlauncher

import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.home.ScreenStyle
import br.paulo.tvlauncher.settings.Extras
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/**
 * Caça de 16/12/2026 (Configurações em grupos): o cabeçalho "Cartões da tela inicial · N de M ligados" contava os cartões
 * ligados UMA vez, ao abrir o grupo. Ligar ou desligar um cartão ali mesmo mudava a linha do cartão, mas o cabeçalho seguia
 * com o número velho até a pessoa sair e voltar ao grupo. Aqui a tela de verdade: alterna um cartão e confere o número.
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi", shadows = [br.paulo.tvlauncher.telas.FocoRealShadow::class])
class ConfigCartoesContadorTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @Before fun preparar() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        br.paulo.tvlauncher.home.SplashOverlay.setEnabled(app, false)
        ScreenStyle.set(app, ScreenStyle.GLASS)
    }

    private fun todas(v: View, saida: MutableList<View> = ArrayList()): List<View> {
        saida += v
        if (v is ViewGroup) for (i in 0 until v.childCount) todas(v.getChildAt(i), saida)
        return saida
    }

    /** "N de M" que o cabeçalho mostra agora (lido do texto da tela, não do código). */
    private fun contador(a: ConfigLauncherActivity): Pair<Int, Int> {
        val cab = todas(a.window.decorView).first { it.tag == "cartoes" }
        val texto = todas(cab).filterIsInstance<TextView>().map { it.text.toString() }.first { "·" in it }
        val m = Regex("""(\d+) \S+ (\d+)""").find(texto.substringAfter("·"))
        assertNotNull("sem 'N de M' em: $texto", m)
        return m!!.groupValues[1].toInt() to m.groupValues[2].toInt()
    }

    @Test fun contadorAcompanhaOCartaoAlternado() {
        val a = Robolectric.buildActivity(ConfigLauncherActivity::class.java, Intent(app, ConfigLauncherActivity::class.java)).setup().get()
        ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS)
        val (antes, total) = contador(a)
        val linha = todas(a.window.decorView).first { it.tag == "extra:CARTAO_PLACAR" }
        val ligar = linha.javaClass.getMethod("ligado", Boolean::class.javaPrimitiveType)

        val estavaLigado = Extras.ligado(app, Extras.Chave.CARTAO_PLACAR)
        Extras.alternar(app, Extras.Chave.CARTAO_PLACAR)
        ligar.invoke(linha, Extras.ligado(app, Extras.Chave.CARTAO_PLACAR))
        val esperado = if (estavaLigado) antes - 1 else antes + 1
        assertEquals("cabeçalho deve recontar após alternar", esperado to total, contador(a))

        Extras.alternar(app, Extras.Chave.CARTAO_PLACAR)
        ligar.invoke(linha, Extras.ligado(app, Extras.Chave.CARTAO_PLACAR))
        assertEquals("e voltar ao número inicial ao religar", antes to total, contador(a))
    }
}
