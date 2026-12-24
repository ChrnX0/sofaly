package br.paulo.tvlauncher

import android.view.View
import android.view.ViewGroup
import br.paulo.tvlauncher.family.Mural
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowLooper

/** Painel rápido: o que a pessoa pediu logo antes de fechar é feito (rodada de depuração, 24/12/2026). */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class QuickPanelLeaveTest {
    private val app get() = RuntimeEnvironment.getApplication()

    /** Espera [ok] valer girando a tela: o trabalho de fundo roda em threads de verdade. */
    private fun waitFor(ms: Long = 10_000, ok: () -> Boolean): Boolean {
        val ate = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < ate) { ShadowLooper.idleMainLooper(); if (ok()) return true; Thread.sleep(20) }
        return ok()
    }

    @Test fun apagarUmRecadoEFecharLogoApagaMesmo() {
        Mural.editar(app) { Mural.adicionar(it, Mural.Lista.RECADOS, "comprar pão") }
        val c = Robolectric.buildActivity(PainelRapidoActivity::class.java).setup()
        val raiz = c.get().window.decorView
        assertTrue("sem o recado no painel", waitFor { raiz.findViewWithTag<View>("r:comprar pão") != null })
        // A medida da rede, que roda a cada 3 s na mesma fila, ainda não voltou.
        val medida = CountDownLatch(1)
        val fundo = PainelRapidoActivity::class.java.getDeclaredField("fundo").apply { isAccessible = true }.get(c.get()) as ExecutorService
        fundo.execute { runCatching { medida.await(10, TimeUnit.SECONDS) } }
        val linha = raiz.findViewWithTag<ViewGroup>("r:comprar pão")
        linha.getChildAt(linha.childCount - 1).performClick()
        c.pause().stop().destroy()
        medida.countDown()
        assertTrue("o recado continuou no mural", waitFor(5_000) { Mural.ler(app).recados.isEmpty() })
    }
}
