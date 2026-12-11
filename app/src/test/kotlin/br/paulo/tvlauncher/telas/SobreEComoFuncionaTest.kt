package br.paulo.tvlauncher.telas

import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.AboutActivity
import br.paulo.tvlauncher.ExtrasActivity
import br.paulo.tvlauncher.ConfigLauncherActivity
import br.paulo.tvlauncher.LicencasActivity
import br.paulo.tvlauncher.home.SplashOverlay
import br.paulo.tvlauncher.resources.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/**
 * Textos fixos das Configurações, sem TV (checklist 549 e 565; 04/12/2026), na tela de verdade:
 * - 565 Sistema › Sobre: versão com o número instalado, a depuração sem fio e a chave do shell (calculada fora da thread
 *   da tela: sai do "calculando"); "Sobre a Sofaly" abre a tela dela e o botão Licenças de lá abre as licenças, e as licenças têm texto.
 * - 549 Família › Como funciona: com o PIN definido, o quadro com as quatro explicações (bloqueado, assistir, tranca, PIN), na
 *   ordem. Sem PIN a aba só mostra "Precisa de um PIN" (o controle parental usa o PIN do painel).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class SobreEComoFuncionaTest {
    private val app get() = RuntimeEnvironment.getApplication()

    private fun esperar(ms: Long) {
        repeat((ms / 100).toInt()) { Thread.sleep(100); ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS) }
    }

    private fun textos(v: View): List<String> = when (v) {
        is TextView -> listOf(v.text.toString())
        is ViewGroup -> (0 until v.childCount).flatMap { textos(v.getChildAt(it)) }
        else -> emptyList()
    }

    private fun abrir(aba: Int): ConfigLauncherActivity {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        SplashOverlay.setEnabled(app, false)
        val c = Robolectric.buildActivity(ConfigLauncherActivity::class.java,
            Intent(app, ConfigLauncherActivity::class.java).putExtra(ConfigLauncherActivity.EXTRA_ABA, aba)).setup().get()
        ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS)
        return c
    }

    /** O texto logo depois do rótulo [rotulo] (o par rótulo/valor do quadro). */
    private fun depoisDe(t: List<String>, rotulo: String): String? = t.indexOf(rotulo).takeIf { it >= 0 }?.let { t.getOrNull(it + 1) }

    private fun linha(v: View, titulo: String): View? {
        if (v.javaClass.simpleName == "LinhaCfg" && textos(v).firstOrNull() == titulo) return v
        return (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { linha(g.getChildAt(it), titulo) } }
    }

    @Test fun sobreMostraVersaoDepuracaoEChave() {
        val c = abrir(6)
        var t = textos(c.window.decorView)
        assertTrue("seção Sobre na aba Sistema", app.getString(R.string.cl_sobre) in t)
        val pi = app.packageManager.getPackageInfo(app.packageName, 0)
        assertEquals("versão com o número instalado", "${pi.versionName ?: app.getString(R.string.cfg_desconhecida)} (${pi.longVersionCode})",
            depoisDe(t, app.getString(R.string.cfg_versao)))
        assertTrue("depuração sem fio diz o que vale",
            depoisDe(t, app.getString(R.string.cfg_depuracao)) in listOf(app.getString(R.string.cfg_depuracao_on), app.getString(R.string.cfg_depuracao_android)))
        // A chave do shell é calculada fora da thread da tela e troca o "calculando".
        var chave: String? = null
        repeat(40) {
            esperar(500)
            t = textos(c.window.decorView)
            chave = depoisDe(t, app.getString(R.string.cfg_chave))
            if (chave != app.getString(R.string.cfg_calculando)) return@repeat
        }
        assertTrue("a chave saiu do \"calculando\" ($chave)", chave != null && chave != app.getString(R.string.cfg_calculando))

        // Licenças e "Conferir na TV" saíram do 1º nível de Sistema (11/12/2026): ficam em Extras › Ferramentas, e Licenças no "Sobre".
        assertTrue("Licenças fora da aba Sistema", linha(c.window.decorView, app.getString(R.string.cfg_licencas)) == null)
        assertTrue("Conferir na TV fora da aba Sistema", linha(c.window.decorView, app.getString(R.string.ver_conferir)) == null)

        // "Sobre a Sofaly" foi para Extras › Ferramentas (11/12/2026, vieses fase 2): a porta de Extras fica no fim de Sistema.
        assertTrue("Sobre fora do 1º nível de Sistema", linha(c.window.decorView, app.getString(R.string.brand_about)) == null)
        linha(c.window.decorView, app.getString(R.string.extras_titulo))!!.performClick()
        val extrasPedido = shadowOf(c).nextStartedActivity
        assertEquals(ExtrasActivity::class.java.name, extrasPedido?.component?.className)
        val extras = Robolectric.buildActivity(ExtrasActivity::class.java, extrasPedido).setup().get()
        fun rotulo(v: View, texto: String): View? = if (v is TextView && v.text.toString() == texto) v
            else (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { rotulo(g.getChildAt(it), texto) } }
        var linhaSobre: View? = rotulo(extras.window.decorView, app.getString(R.string.brand_about))
        while (linhaSobre != null && !linhaSobre.isClickable) linhaSobre = linhaSobre.parent as? View
        linhaSobre!!.performClick()
        val sobrePedido = shadowOf(extras).nextStartedActivity
        assertEquals(AboutActivity::class.java.name, sobrePedido?.component?.className)
        val sobre = Robolectric.buildActivity(AboutActivity::class.java, sobrePedido).setup().get()
        fun botao(v: View, texto: String): View? = if (v is TextView && v.text.toString() == texto) v
            else (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { botao(g.getChildAt(it), texto) } }
        botao(sobre.window.decorView, app.getString(R.string.cfg_licencas))!!.performClick()
        val pedido = shadowOf(sobre).nextStartedActivity
        assertEquals(LicencasActivity::class.java.name, pedido?.component?.className)
        val lic = Robolectric.buildActivity(LicencasActivity::class.java, pedido).setup().get()
        esperar(1500)
        val tl = textos(lic.window.decorView).joinToString("\n")
        assertTrue("as licenças têm texto (${tl.length} letras)", tl.length > 500 && tl.contains("License", ignoreCase = true))
        lic.finish(); sobre.finish(); c.finish()
    }

    @Test fun comoFuncionaDaFamiliaTemAsQuatroExplicacoes() {
        // Sem PIN a aba só pede para definir um; com ele aparece o controle parental e o "Como funciona".
        br.paulo.tvlauncher.panel.PainelArmazem.definirPin(app, "135790")
        val c = abrir(2)
        val t = textos(c.window.decorView)
        val i = t.indexOf(app.getString(R.string.cl_como_funciona))
        assertTrue("seção Como funciona na aba Família: $t", i >= 0)
        val esperado = listOf(
            R.string.cl_cf_bloqueado, R.string.cl_cf_bloqueado_det, R.string.cl_cf_assistir, R.string.cl_cf_assistir_det,
            R.string.cl_cf_tranca, R.string.cl_cf_tranca_det, R.string.cl_cf_pin, R.string.cl_cf_pin_det).map(app::getString)
        assertEquals("as quatro explicações, na ordem, logo depois do título", esperado, t.subList(i + 1, i + 1 + esperado.size))
        c.finish()
    }
}
