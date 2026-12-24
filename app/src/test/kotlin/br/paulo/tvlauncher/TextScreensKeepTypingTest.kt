package br.paulo.tvlauncher

import android.app.Activity
import android.content.res.Configuration
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowLooper

/**
 * O controle Bluetooth que dorme e volta muda `keyboard`/`navigation` na configuração. Sem declarar isso no manifesto, o
 * Android recria a tela e o texto digitado (e a caixa aberta) somem: acontecia com quem escrevia pelo celular (24/12/2026).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
@ConscryptMode(ConscryptMode.Mode.OFF)
class TextScreensKeepTypingTest {
    private fun campo(v: View): EditText? = when (v) {
        is EditText -> v
        is ViewGroup -> (0 until v.childCount).firstNotNullOfOrNull { campo(v.getChildAt(it)) }
        else -> null
    }

    private fun <T : Activity> digitarEVoltarOControle(tela: Class<T>) {
        val c = Robolectric.buildActivity(tela).setup()
        val antes = c.get()
        val ate = System.currentTimeMillis() + 10_000
        while (campo(antes.window.decorView) == null && System.currentTimeMillis() < ate) { ShadowLooper.idleMainLooper(); Thread.sleep(20) }
        val e = campo(antes.window.decorView)
        assertNotNull("${tela.simpleName}: o campo não apareceu", e)
        e!!.setText("a TV trava")
        val nova = Configuration(antes.resources.configuration).apply {
            keyboard = if (keyboard == Configuration.KEYBOARD_QWERTY) Configuration.KEYBOARD_NOKEYS else Configuration.KEYBOARD_QWERTY
            navigation = if (navigation == Configuration.NAVIGATION_DPAD) Configuration.NAVIGATION_NONAV else Configuration.NAVIGATION_DPAD
        }
        c.configurationChange(nova)
        ShadowLooper.idleMainLooper()
        assertSame("${tela.simpleName} foi recriada quando o controle voltou", antes, c.get())
        assertEquals("a TV trava", campo(c.get().window.decorView)?.text?.toString())
        c.pause().stop().destroy()
    }

    @Test fun relatoDeProblemaFicaComOTexto() = digitarEVoltarOControle(RelatarProblemaActivity::class.java)

    @Test fun buscaFicaComOTexto() = digitarEVoltarOControle(BuscaActivity::class.java)

    /** As telas cujos campos moram em caixas: a recriação fechava a caixa. A lista é a do comentário no manifesto. */
    @Test fun telasComCaixaDeTextoDeclaramOControle() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        val pedidos = android.content.pm.ActivityInfo.CONFIG_KEYBOARD or android.content.pm.ActivityInfo.CONFIG_KEYBOARD_HIDDEN or
            android.content.pm.ActivityInfo.CONFIG_NAVIGATION
        for (n in listOf("CuidarDeLonge", "Rotinas", "Cenas", "Dns", "FotoPerfil", "ServicosFilmes", "Casas", "Receitas", "RelatarProblema",
            "ConfigLauncher", "Alarmes", "PainelRapido", "Extras", "BackupNoturno", "Vault", "Busca", "HospedeBoasVindas", "Storage",
            "BloqueioCanais", "FamiliaConectada")) {
            val i = app.packageManager.getActivityInfo(android.content.ComponentName(app.packageName, "br.paulo.tvlauncher.${n}Activity"), 0)
            assertTrue("${n}Activity recria quando o controle volta", i.configChanges and pedidos == pedidos)
        }
    }
}
