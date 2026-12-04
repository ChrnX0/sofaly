package br.paulo.tvlauncher.telas

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.AppContext
import br.paulo.tvlauncher.AppIdentity
import br.paulo.tvlauncher.ConfigLauncherActivity
import br.paulo.tvlauncher.TvOwner
import br.paulo.tvlauncher.home.Home
import br.paulo.tvlauncher.home.SplashOverlay
import br.paulo.tvlauncher.resources.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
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
 * Configurações › Sistema › Devolver a tela inicial ao Google, sem TV (checklist 564; 04/12/2026). Na Sala a linha é
 * "NÃO TOCAR" (ela solta a HOME fixa do Device Owner); aqui o dono e a HOME fixa são os do Robolectric:
 * - com o launcher do Google instalado, a linha aparece; OK marca a HOME como devolvida (os vigias da tecla HOME
 *   param), tira a HOME fixa do dono, abre a tela inicial do sistema, e a linha vira "Usar o Sofaly como tela inicial";
 * - OK de novo repõe a HOME fixa e os vigias voltam;
 * - sem o launcher do Google (e sem ter devolvido) a linha não aparece.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class DevolverHomeFluxoTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @Before fun preparar() {
        ChaveiroDeTeste.instalar(); AppContext.app = app
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        SplashOverlay.setEnabled(app, false)
    }

    private fun launcherDoGoogle() = shadowOf(app.packageManager).installPackage(PackageInfo().apply {
        packageName = Home.LAUNCHERX
        applicationInfo = ApplicationInfo().apply { packageName = Home.LAUNCHERX; flags = ApplicationInfo.FLAG_INSTALLED; enabled = true }
    })

    private fun virarDono() =
        shadowOf(app.getSystemService(DevicePolicyManager::class.java)).setDeviceOwner(AppIdentity.admin(app))

    /** As atividades fixas do nosso pacote que respondem à HOME (o que o Device Owner pôs com addPersistentPreferredActivity). */
    private fun homeFixa(): List<ComponentName> {
        val filtros = ArrayList<IntentFilter>(); val comps = ArrayList<ComponentName>()
        shadowOf(app.packageManager).getPersistentPreferredActivities(filtros, comps, app.packageName)
        return comps.filterIndexed { i, _ -> filtros[i].hasCategory(Intent.CATEGORY_HOME) }
    }

    private fun textos(v: View): List<String> = when (v) {
        is TextView -> listOf(v.text.toString())
        is ViewGroup -> (0 until v.childCount).flatMap { textos(v.getChildAt(it)) }
        else -> emptyList()
    }

    private fun linha(v: View, titulo: String): View? {
        if (v.javaClass.simpleName == "LinhaCfg" && textos(v).firstOrNull() == titulo) return v
        return (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { linha(g.getChildAt(it), titulo) } }
    }

    private fun s(id: Int) = app.getString(id)

    private fun abrirSistema(): ConfigLauncherActivity {
        val c = Robolectric.buildActivity(ConfigLauncherActivity::class.java,
            Intent(app, ConfigLauncherActivity::class.java).putExtra(ConfigLauncherActivity.EXTRA_ABA, 6)).setup().get()
        ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS)
        return c
    }

    @Test fun devolverERetomarATelaInicial() {
        launcherDoGoogle(); virarDono()
        assertTrue(TvOwner.holdHome(app))
        val nossa = ComponentName(app, AppIdentity.className("MainActivity"))
        assertEquals("o dono fixou a nossa HOME", listOf(nossa), homeFixa())
        assertTrue("os vigias seguram a HOME", Home.segurarHome(app))

        val c = abrirSistema()
        val l = linha(c.window.decorView, s(R.string.home_devolver))!!
        assertTrue(textos(l).contains(s(R.string.home_devolver_det)))
        while (shadowOf(app).nextStartedActivity != null) Unit   // o que a aba abriu ao montar não conta
        l.performClick()
        assertTrue(Home.devolvida(app))
        assertFalse("os vigias soltam a HOME", Home.segurarHome(app))
        assertTrue("a HOME fixa do dono saiu", homeFixa().isEmpty())
        val aberta = shadowOf(app).nextStartedActivity
        assertEquals(Intent.ACTION_MAIN, aberta.action)
        assertTrue("abriu a tela inicial do sistema", aberta.hasCategory(Intent.CATEGORY_HOME))
        assertNull("sem componente: quem responde é o Google", aberta.component)

        // A aba se redesenha e a mesma linha agora traz o Sofaly de volta.
        ShadowLooper.idleMainLooper(600, TimeUnit.MILLISECONDS)
        assertNull(linha(c.window.decorView, s(R.string.home_devolver)))
        val volta = linha(c.window.decorView, s(R.string.home_retomar))!!
        volta.performClick()
        assertFalse(Home.devolvida(app))
        assertTrue(Home.segurarHome(app))
        assertEquals("a HOME fixa voltou", listOf(nossa), homeFixa())
        ShadowLooper.idleMainLooper(600, TimeUnit.MILLISECONDS)
        assertTrue(linha(c.window.decorView, s(R.string.home_devolver)) != null)
        c.finish()
    }

    @Test fun semOLauncherDoGoogleNaoHaLinha() {
        virarDono()
        assertFalse(Home.launcherxAtivo(app))
        val c = abrirSistema()
        assertNull(linha(c.window.decorView, s(R.string.home_devolver)))
        assertNull(linha(c.window.decorView, s(R.string.home_retomar)))
        c.finish()
    }
}
