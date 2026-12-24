package br.paulo.tvlauncher

import android.app.Application
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import br.paulo.tvlauncher.screensaver.PluginWidget
import br.paulo.tvlauncher.home.PluginWidgetsTv
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/** Pôr um widget espera até 15 s pelo shell; o que a pessoa mudou na grade nesse tempo tem de ficar (24/12/2026). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
class WidgetAddWaitTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    private val a = PluginWidget.Escolhido(901, "app.a/app.a.W", 0, 0, 3, 2)
    private val b = PluginWidget.Escolhido(902, "app.b/app.b.W", 6, 0, 3, 2)

    @After fun desmontar() { TvShell.runner = null }

    /** Põe um widget novo e roda [enquanto] na hora em que o shell é chamado. */
    private fun por(enquanto: () -> Unit): PluginWidgetsTv.Resultado {
        val awm = Shadows.shadowOf(AppWidgetManager.getInstance(ctx))
        awm.setAllowedToBindAppWidgets(false)
        TvShell.runner = java.lang.reflect.Proxy.newProxyInstance(javaClass.classLoader, arrayOf(TvShell.Runner::class.java)) { _, m, _ ->
            if (m.name == "run") { enquanto(); awm.setAllowedToBindAppWidgets(true); "" } else if (m.returnType == Boolean::class.javaPrimitiveType) true else null
        } as TvShell.Runner
        val info = AppWidgetProviderInfo().apply { provider = ComponentName("app.novo", "app.novo.W"); minWidth = 100; minHeight = 100 }
        return PluginWidgetsTv.adicionar(ctx, info, 100f, 100f).first
    }

    @Test fun widgetTiradoDuranteAEsperaNaoVolta() {
        PluginWidgetsTv.salvar(ctx, listOf(a, b))
        assertEquals(PluginWidgetsTv.Resultado.OK, por { PluginWidgetsTv.remover(ctx, a.id) })
        assertEquals(listOf("app.b", "app.novo"), PluginWidgetsTv.escolhidos(ctx).map { it.pacote })
    }

    @Test fun widgetMovidoDuranteAEsperaFicaNoLugarNovoEONovoNaoCaiEmCima() {
        val canto = PluginWidget.COLS - b.w
        PluginWidgetsTv.salvar(ctx, listOf(b.copy(x = 0)))   // o novo iria para o canto de cima à direita
        assertEquals(PluginWidgetsTv.Resultado.OK, por { PluginWidgetsTv.salvar(ctx, listOf(b.copy(x = canto))) })
        val l = PluginWidgetsTv.escolhidos(ctx)
        assertEquals(canto to 0, l.first { it.id == b.id }.let { it.x to it.y })
        val novo = l.first { it.pacote == "app.novo" }
        assertEquals("caiu em cima do que foi movido", true, PluginWidget.livre(l, novo.id, novo.x, novo.y, novo.w, novo.h))
    }
}
