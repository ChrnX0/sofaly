package br.paulo.tvlauncher

import android.app.Activity
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.TextView
import br.paulo.tvlauncher.home.Moldura
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowLooper

/**
 * A legenda "Tocando agora" das telas de lista (Moldura) contra os defeitos da caça r29: desligada nas Configurações, sai
 * das telas que ficaram na pilha na volta (antes seguia consultando o sistema a cada 20 s); refazer a tela não soma
 * ouvintes no observador da janela; e ela lê o que toca pela opção dela, sem a chave da pílula da HOME.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class MolduraLegendaTest {
    /** Uma tela de lista qualquer: a Moldura escolhe as telas pelo nome curto da classe. */
    class LicencasActivity : Activity() {
        override fun onCreate(salvo: Bundle?) { super.onCreate(salvo); refazer() }
        fun refazer() = setContentView(FrameLayout(this).apply { addView(TextView(context).apply { text = "Lista" }) })
    }

    @After fun limpar() = Moldura.definirTocando(org.robolectric.RuntimeEnvironment.getApplication(), false)

    private fun legenda(a: Activity): View? =
        a.findViewById<ViewGroup>(android.R.id.content)?.findViewWithTag("moldura-tocando")

    /** Quantos ouvintes de rolagem a janela tem (o campo do Android; só para contar). */
    private fun ouvintesDeRolagem(a: Activity): Int {
        val vto = a.window.decorView.viewTreeObserver
        val lista = ViewTreeObserver::class.java.getDeclaredField("mOnScrollChangedListeners").apply { isAccessible = true }.get(vto)
            ?: return 0
        return lista.javaClass.getDeclaredMethod("size").apply { isAccessible = true }.invoke(lista) as Int
    }

    @Test fun desligadaSaiDaTelaNaVolta() {
        Moldura.definirTocando(org.robolectric.RuntimeEnvironment.getApplication(), true)
        val ctl = Robolectric.buildActivity(LicencasActivity::class.java).setup()
        ShadowLooper.idleMainLooper()
        assertNotNull("ligada: a legenda está na tela", legenda(ctl.get()))
        // A pessoa vai às Configurações, desliga e volta: a tela que ficou na pilha retoma.
        ctl.pause()
        Moldura.definirTocando(ctl.get(), false)
        ctl.resume()
        ShadowLooper.idleMainLooper()
        assertNull("desligada: a legenda sai na volta", legenda(ctl.get()))
    }

    @Test fun refazerATelaNaoSomaOuvintes() {
        Moldura.definirTocando(org.robolectric.RuntimeEnvironment.getApplication(), true)
        val ctl = Robolectric.buildActivity(LicencasActivity::class.java).setup()
        ShadowLooper.idleMainLooper()
        assertNotNull(legenda(ctl.get()))
        val antes = ouvintesDeRolagem(ctl.get())
        repeat(3) {
            // Como as Boas-vindas depois de uma permissão: setContentView de novo e a legenda volta na retomada.
            ctl.get().refazer()
            ctl.pause().resume()
            ShadowLooper.idleMainLooper()
            assertNotNull("a legenda volta na retomada", legenda(ctl.get()))
        }
        assertEquals("cada legenda nova leva os ouvintes da antiga junto", antes, ouvintesDeRolagem(ctl.get()))
    }

    @Test fun lePelaOpcaoDelaSemAPilulaDaHome() {
        val moldura = CodeSource.file("Moldura.kt").readText()
        assertTrue(moldura.contains("TocandoAgoraTv.paraDescanso(a.applicationContext)"))
        assertFalse("paraHome exige a pílula da HOME e traz a capa pelo binder", moldura.contains("TocandoAgoraTv.paraHome("))
        // Ligar a legenda liga o ouvinte de notificações, como a opção do descanso.
        assertTrue(CodeSource.file("ConfigAppearanceTab.kt").readText().contains("TocandoAgoraTv.ajustar(app, true)"))
        assertTrue(CodeSource.file("TocandoAgoraTv.kt").readText().contains("Moldura.tocandoLigado(ctx)"))
    }
}
