package br.paulo.tvlauncher.telas

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.view.FocusFinder
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.AppIdentity
import br.paulo.tvlauncher.ConfigLauncherActivity
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/**
 * Todo item focável se alcança com as setas (caça de acessibilidade e D-pad, 04/12/2026). Quem usa só o controle chega a
 * um item andando de foco em foco a partir de onde a tela começa; um item que nenhuma seta alcança existe só para quem
 * tem toque. Aqui, em cada tela que abre sem dados e em cada aba das Configurações, o grafo das 4 setas (o mesmo
 * FocusFinder que o Android usa, com os nextFocus*Id de cada view) parte do foco inicial; quem ficar de fora reprova.
 * Também confere a volta: de cada item alcançado, as setas têm que levar a pelo menos metade da tela (sem beco onde o foco fique preso). E a tela não pode abrir com o foco numa rolagem (sem destaque). Telas que trocam o foco à mão no onKeyDown (a HOME e as desenhadas à mão) ficam em [MAO], com o motivo. Só roda com -Ptelas.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class AlcanceDoControleTest {
    companion object {
        val MAO = mapOf(
            "MainActivity" to "HOME: a cruz e a ilha andam pelo onKeyDown, não pelo FocusFinder",
        )
        private val SETAS = intArrayOf(View.FOCUS_UP, View.FOCUS_DOWN, View.FOCUS_LEFT, View.FOCUS_RIGHT)
    }

    private fun esperar(ms: Long) = ShadowLooper.idleMainLooper(ms, TimeUnit.MILLISECONDS)

    private fun nome(v: View): String {
        val t = ArrayList<String>()
        fun andar(x: View) { if (x is TextView && x.text.isNotBlank()) t += x.text.toString(); if (x is ViewGroup) for (k in 0 until x.childCount) andar(x.getChildAt(k)) }
        andar(v)
        return (v.contentDescription?.toString()?.takeIf { it.isNotBlank() } ?: t.joinToString(" / ")).take(50)
            .ifBlank { v.javaClass.simpleName + "#" + v.id }
    }

    /** Focáveis que a pessoa vê, dentro da tela. */
    private fun focaveis(raiz: View): List<View> {
        val l = ArrayList<View>(); raiz.addFocusables(l, View.FOCUS_DOWN)
        val r = android.graphics.Rect()
        return l.filter { it.isShown && it.getGlobalVisibleRect(r) && r.width() > 0 && r.height() > 0 }
    }

    private fun alcancaveis(raiz: ViewGroup, inicio: View): Set<View> {
        val vistos = LinkedHashSet<View>(); val fila = ArrayDeque<View>()
        vistos += inicio; fila += inicio
        while (fila.isNotEmpty()) {
            val v = fila.removeFirst()
            for (d in SETAS) {
                val p = FocusFinder.getInstance().findNextFocus(raiz, v, d) ?: continue
                if (vistos.add(p)) fila += p
            }
        }
        return vistos
    }

    @Test fun todoItemSeAlcancaComAsSetas() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        val app = RuntimeEnvironment.getApplication()
        br.paulo.tvlauncher.home.SplashOverlay.setEnabled(app, false)
        @Suppress("DEPRECATION")
        val nomes = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_ACTIVITIES).activities.orEmpty()
            .map { (it.targetActivity ?: it.name).removePrefix("${AppIdentity.NAMESPACE}.") }
            .filter { !it.contains('.') && it !in MAO }.distinct().sorted()
        val nAbas = Robolectric.buildActivity(ConfigLauncherActivity::class.java).setup().let { c ->
            esperar(1000)
            val m = ConfigLauncherActivity::class.java.declaredMethods
                .first { (it.name == "getAbas" || it.name.startsWith("getAbas$")) && it.parameterCount == 0 }.apply { isAccessible = true }
            (m.invoke(c.get()) as List<*>).size.also { runCatching { c.pause().stop().destroy() } }
        }
        val alvos: List<Pair<String, Intent>> = nomes.map { n -> n to Intent().setClassName(app, "${AppIdentity.NAMESPACE}.$n") } +
            (0 until nAbas).map { i -> "Configurações/aba$i" to Intent(app, ConfigLauncherActivity::class.java).putExtra(ConfigLauncherActivity.EXTRA_ABA, i) }
        val presos = ArrayList<String>()
        var telas = 0; var itens = 0
        for ((tela, intent) in alvos) {
            val cls = Class.forName(intent.component!!.className).asSubclass(Activity::class.java)
            val c = try { Robolectric.buildActivity(cls, intent).setup().also { esperar(1500) } } catch (_: Throwable) { continue }
            try {
                val a = c.get()
                if (a.isFinishing) continue
                val raiz = a.window.decorView as ViewGroup
                val todos = focaveis(raiz)
                if (todos.size < 2) continue
                val inicio = raiz.findFocus() ?: todos.first()
                // Foco inicial numa rolagem: ela não tem destaque e o leitor lê a coluna inteira (Casas e Cenas, 04/12/2026).
                if (inicio is android.widget.ScrollView || inicio is androidx.core.widget.NestedScrollView || inicio is android.widget.HorizontalScrollView)
                    presos += "$tela: a tela abre com o foco na rolagem (${inicio.javaClass.simpleName}), sem item destacado"
                val chega = alcancaveis(raiz, inicio)
                val fora = todos.filter { it !in chega }
                // Foco preso (09/12/2026): a navegação por setas é geométrica e não simétrica (voltar ao ponto de partida não é
                // garantido), então o critério é outro: de cada item alcançado as setas têm que levar a pelo menos metade da
                // tela. Um item cujo alcance é minúsculo é um beco onde o foco fica preso.
                val minimo = (chega.size + 1) / 2
                val becos = chega.filter { it !== inicio && alcancaveis(raiz, it).size < minimo }
                if (becos.isNotEmpty()) presos += "$tela: o foco fica preso (alcança menos de $minimo de ${chega.size} itens) a partir de " +
                    becos.take(8).joinToString { "\"${nome(it)}\" (${alcancaveis(raiz, it).size})" } + (if (becos.size > 8) " e mais ${becos.size - 8}" else "")
                telas++; itens += todos.size
                if (fora.isNotEmpty()) presos += "$tela (começa em \"${nome(inicio)}\"): " + fora.take(8).joinToString { "\"${nome(it)}\"" } +
                    (if (fora.size > 8) " e mais ${fora.size - 8}" else "") + " de ${todos.size}"
            } finally { runCatching { c.pause().stop().destroy() }; esperar(50) }
        }
        println("AlcanceDoControle: $telas telas, $itens itens focáveis")
        assertTrue("telas testadas: $telas", telas > 20)
        assertTrue("Itens que nenhuma seta alcança (${presos.size} telas):\n" + presos.joinToString("\n"), presos.isEmpty())
    }
}
