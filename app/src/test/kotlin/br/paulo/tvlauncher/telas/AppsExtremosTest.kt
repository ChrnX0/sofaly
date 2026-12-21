package br.paulo.tvlauncher.telas

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.MainActivity
import br.paulo.tvlauncher.home.AllAppsLayout
import br.paulo.tvlauncher.home.AllAppsScreen
import br.paulo.tvlauncher.home.SplashOverlay
import br.paulo.tvlauncher.home.abrirTodos
import br.paulo.tvlauncher.home.fecharTodos
import br.paulo.tvlauncher.settings.Extras
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

/**
 * Caça de 04/12/2026 (dados extremos): a HOME e "Todos os apps" com 0 apps, com 500 apps e com nomes de app absurdos
 * (300 letras, só emoji, árabe, vazio, com quebra de linha). Nada pode cair (em nenhuma thread), o foco não pode sumir e
 * um nome enorme não pode empurrar o resto da tela.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class AppsExtremosTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val quedas = CopyOnWriteArrayList<Throwable>()
    private var antes: Thread.UncaughtExceptionHandler? = null

    @Before fun preparar() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        SplashOverlay.setEnabled(app, false)
        System.setProperty("https.proxyHost", "127.0.0.1"); System.setProperty("https.proxyPort", "9")
        antes = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e -> quedas.add(RuntimeException("thread ${t.name}", e)) }
    }

    @After fun limpar() {
        Thread.setDefaultUncaughtExceptionHandler(antes)
        Extras.definirNumero(app, AllAppsLayout.KEY, AllAppsLayout.Mode.SHELVES.ordinal)
        System.clearProperty("https.proxyHost"); System.clearProperty("https.proxyPort")
    }

    private fun instalar(nomes: List<String>) {
        val pm = shadowOf(app.packageManager)
        nomes.forEachIndexed { i, nome ->
            val pacote = "com.extremo.app$i"
            val ai = ApplicationInfo().apply { packageName = pacote; nonLocalizedLabel = nome; uid = 20_000 + i; flags = ApplicationInfo.FLAG_INSTALLED }
            val c = ComponentName(pacote, "$pacote.Principal")
            pm.installPackage(PackageInfo().apply { packageName = pacote; applicationInfo = ai })
            pm.addOrUpdateActivity(ActivityInfo().apply { packageName = pacote; name = c.className; applicationInfo = ai; exported = true })
            pm.addIntentFilterForActivity(c, IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER) })
        }
    }

    private fun esperar(vezes: Int = 6) = repeat(vezes) { Thread.sleep(100); ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS) }

    private fun tecla(a: MainActivity, codigo: Int) {
        a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, codigo)); a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, codigo))
        ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
    }

    private fun textos(v: View): List<TextView> {
        if (v.visibility != View.VISIBLE) return emptyList()
        if (v is TextView) return listOf(v)
        if (v is ViewGroup) return (0 until v.childCount).flatMap { textos(v.getChildAt(it)) }
        return emptyList()
    }

    private fun cartoes(v: View): Int {
        if (v.visibility != View.VISIBLE) return 0
        val aqui = if (v.tag is AllAppsScreen.Card) 1 else 0
        return aqui + ((v as? ViewGroup)?.let { g -> (0 until g.childCount).sumOf { cartoes(g.getChildAt(it)) } } ?: 0)
    }

    /** Abre a HOME, anda pela cruz, abre as 3 formas de Todos os apps e anda nelas. Devolve o que mediu, por forma. */
    private fun percorrer(rotulo: String, esperados: Int, conferirTela: (MainActivity, String) -> Unit = { _, _ -> }): List<String> {
        val medidas = ArrayList<String>()
        for (m in AllAppsLayout.Mode.entries) {
            Extras.definirNumero(app, AllAppsLayout.KEY, m.ordinal)
            val c = Robolectric.buildActivity(MainActivity::class.java).setup()
            val a = c.get()
            try {
                // A carga roda fora da tela: com 500 apps (ícone e banner de cada um) leva mais que as esperas de sempre.
                val t = System.nanoTime()
                fun lidos() = a.instalados.count { it.pacote.startsWith("com.extremo.") }
                esperar(); esperar()
                while (lidos() < esperados && System.nanoTime() - t < 90_000_000_000L) esperar(2)
                medidas += "carga: ${(System.nanoTime() - t) / 1_000_000} ms"
                assertEquals("$rotulo: apps lidos", esperados, lidos())
                assertNotNull("$rotulo: a HOME sem foco", a.currentFocus)
                repeat(12) { tecla(a, KeyEvent.KEYCODE_DPAD_RIGHT) }
                repeat(4) { tecla(a, KeyEvent.KEYCODE_DPAD_DOWN) }
                conferirTela(a, "$rotulo/home")
                val t0 = System.nanoTime()
                a.abrirTodos(); esperar()
                val ms = (System.nanoTime() - t0) / 1_000_000
                val tela = a.telaTodos!!
                medidas += "${m.name}: ${cartoes(tela)} cartões, ${ms} ms"
                repeat(30) { tecla(a, KeyEvent.KEYCODE_DPAD_RIGHT) }
                repeat(30) { tecla(a, KeyEvent.KEYCODE_DPAD_DOWN) }
                if (esperados > 0) assertTrue("$rotulo ${m.name}: o foco sumiu em Todos os apps", a.currentFocus != null && tela.findFocus() != null)
                conferirTela(a, "$rotulo/todos-${m.name}")
                repeat(30) { tecla(a, KeyEvent.KEYCODE_DPAD_UP) }
                a.fecharTodos(); esperar(2)
                assertNotNull("$rotulo ${m.name}: a HOME sem foco depois de fechar Todos", a.currentFocus)
            } finally { c.pause().stop().destroy() }
            esperar(2)
        }
        assertTrue("$rotulo: caiu ${quedas.map { "$it <- ${it.cause}" }}", quedas.isEmpty())
        println("AppsExtremos $rotulo: $medidas")
        return medidas
    }

    @Test fun nenhumApp() { percorrer("0 apps", 0) }

    @Test fun quinhentosApps() {
        instalar((1..500).map { "App número $it" })
        percorrer("500 apps", 500)
    }

    @Test fun nomesAbsurdos() {
        val nomes = listOf(
            "Aplicativo " + "comprido ".repeat(40),        // ~370 letras
            "😀🎬📺🍿🎮😀🎬📺🍿🎮😀🎬📺🍿🎮",
            "تلفزيون مباشر للأطفال والعائلة",
            "",
            "   ",
            "Duas\nlinhas\nou mais\nquatro",
            "W".repeat(120),
        )
        instalar(nomes)
        percorrer("nomes absurdos", nomes.size) { a, onde ->
            // Nenhum texto da tela passa de 3 linhas nem sai da largura da tela (um nome enorme não empurra a cruz).
            val largura = a.window.decorView.width
            for (tv in textos(a.window.decorView)) {
                val l = tv.layout ?: continue
                if (tv.text.isEmpty() || tv.width == 0) continue
                val trecho = tv.text.toString().take(30)
                assertTrue("$onde: '$trecho' com ${l.lineCount} linhas", l.lineCount <= 4 || tv.maxLines in 1..4)
                assertTrue("$onde: '$trecho' com ${tv.width} px de largura (tela $largura)", tv.width <= largura)
            }
        }
    }
}
