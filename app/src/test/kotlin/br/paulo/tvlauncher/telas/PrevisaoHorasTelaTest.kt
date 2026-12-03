package br.paulo.tvlauncher.telas

import android.graphics.Rect
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.PrevisaoActivity
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.settings.Extras
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/**
 * Caça 03/12/2026, tela de Previsão: (1) "Próximas 24 horas" parecia acabar às 23h (às 14h a faixa cabe até 23h na TV e
 * nada dizia que seguia pelo dia seguinte); (2) a 3ª tela se chamava "Detalhes, ar, sol e lua" sem o cartão do ar.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34])
class PrevisaoHorasTelaTest {
    @After fun limpar() { PrevisaoActivity.dadosDeTeste = null }

    /** A previsão fixa da ClimaTelaTest (sábado 21/11, 72 horas desde a meia-noite), com "agora" às [agora]. */
    private fun previsao(agora: String, semAr: Boolean = false): JSONObject = ClimaTelaTest().previsao().apply {
        getJSONObject("current").put("time", agora)
        if (semAr) put("air_quality", JSONObject())   // como o MET Norway e os modelos abertos: sem índice do ar
    }

    private fun abrir(p: JSONObject): PrevisaoActivity {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        PrevisaoActivity.dadosDeTeste = p
        val a = Robolectric.buildActivity(PrevisaoActivity::class.java).setup().get()
        repeat(150) { if (faixa(a.window.decorView) == null) { Thread.sleep(100); ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS) } }
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
        return a
    }

    private fun tecla(a: PrevisaoActivity, k: Int) {
        a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, k)); a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, k))
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
    }

    @Config(qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
    @Test fun proximas24HorasPassamDaMeiaNoite() {
        val a = abrir(previsao("2026-11-21T14:00"))
        tecla(a, KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals(1, a.paginaAtual)
        val sv = faixa(a.window.decorView)!!
        val celulas = (sv.getChildAt(0) as ViewGroup).let { f -> (0 until f.childCount).map { f.getChildAt(it) } }
        val nomes = celulas.map { it.contentDescription.toString().substringBefore(",") }
        assertEquals("24 horas a partir de agora: $nomes", 24, celulas.size)
        assertEquals("Agora", nomes.first())
        assertEquals("a última é amanhã às 13h: $nomes", "13h", nomes.last())
        // A meia-noite diz o dia que começa (domingo, 22/11): a faixa não parece acabar às 23h.
        assertEquals("a virada do dia tem o nome do dia: $nomes", "Dom 0h", nomes[10])
        assertTrue("a borda da faixa esmaece: há mais horas além da TV", sv.isHorizontalFadingEdgeEnabled)
        // Direita anda até a última hora, e ela aparece inteira.
        repeat(23) { tecla(a, KeyEvent.KEYCODE_DPAD_RIGHT) }
        assertTrue("o foco chega à 24ª hora", celulas.last().hasFocus() || celulas.last().isFocused)
        val r = Rect()
        assertTrue("a 24ª hora fica à mostra", celulas.last().getGlobalVisibleRect(r) && r.width() >= celulas.last().width)
        a.finish()
    }

    @Config(qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
    @Test fun semArOTituloNaoFalaDoAr() {
        val a = abrir(previsao("2026-11-21T14:00", semAr = true))
        val comLua = Extras.ligado(a, Extras.Chave.CARTAO_LUA)
        val esperado = a.getString(if (comLua) R.string.cl_pg_detalhes_sol_lua else R.string.cl_pg_detalhes_sol)
        tecla(a, KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals(1, a.paginaAtual)
        val textos = textos(a.window.decorView)
        assertFalse("nenhum \"${a.getString(R.string.cl_pg_detalhes)}\" sem o cartão do ar: $textos",
            textos.contains(a.getString(R.string.cl_pg_detalhes)))
        assertTrue("a seta diz \"$esperado\": $textos", textos.contains(esperado))
        // Da 1ª, cima vai à 3ª e o foco entra nela (antes o alvo era o cartão do ar, que não estava na tela).
        tecla(a, KeyEvent.KEYCODE_DPAD_UP)
        assertEquals(0, a.paginaAtual)
        tecla(a, KeyEvent.KEYCODE_DPAD_UP)
        assertEquals(2, a.paginaAtual)
        val foco = a.window.decorView.findFocus()
        assertTrue("o foco está na 3ª tela, à mostra: $foco", foco != null && foco.isShown)
        a.finish()
    }

    @Config(qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
    @Test fun comArOTituloFalaDoAr() {
        val a = abrir(previsao("2026-11-21T14:00"))
        val comLua = Extras.ligado(a, Extras.Chave.CARTAO_LUA)
        val esperado = a.getString(if (comLua) R.string.cl_pg_detalhes else R.string.cl_pg_detalhes_ar_sol)
        tecla(a, KeyEvent.KEYCODE_DPAD_DOWN)
        assertTrue("a seta diz \"$esperado\"", textos(a.window.decorView).contains(esperado))
        a.finish()
    }

    private fun textos(v: View): List<String> = when (v) {
        is TextView -> if (v.isShown) listOf(v.text.toString()) else emptyList()
        is ViewGroup -> (0 until v.childCount).flatMap { textos(v.getChildAt(it)) }
        else -> emptyList()
    }

    private fun faixa(v: View): HorizontalScrollView? = when (v) {
        is HorizontalScrollView -> v
        is ViewGroup -> (0 until v.childCount).firstNotNullOfOrNull { faixa(v.getChildAt(it)) }
        else -> null
    }
}
