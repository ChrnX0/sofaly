package br.paulo.tvlauncher.telas

import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.BoasVindasActivity
import br.paulo.tvlauncher.resources.R
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

/**
 * Primeira abertura, "Para quem é esta TV?" (Revisão 03/12/2026, build da Play instalado do zero): "TV do gamer" saía
 * cortada seca na borda de baixo (legenda em y 1021 de 1080). As 6 respostas não cabem em 540 dp, então a lista rola:
 *  - com mais linhas embaixo, a borda esmaece (nada de corte seco);
 *  - cada resposta, com o foco, aparece inteira dentro da lista e da tela, e fora do degradê quando há mais embaixo.
 * Roda com -Ptelas.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34])
class WelcomeListScrollTest {
    @Config(qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
    @Test fun portugues() = conferir()

    @Config(qualifiers = "en-w960dp-h540dp-land-television-xhdpi")
    @Test fun ingles() = conferir()

    private fun conferir() {
        // Na TV não existe "modo toque": sem isto o requestFocus() não pega.
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        val a = Robolectric.buildActivity(BoasVindasActivity::class.java).setup().get()
        ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS)
        val raiz = a.window.decorView
        val rolagem = achar(raiz) { it is ScrollView } as ScrollView
        val lista = rolagem.getChildAt(0)
        assertTrue("a lista precisa rolar para o teste valer", lista.height > rolagem.height)
        assertTrue("linha cortada na borda de baixo sem esmaecer",
            rolagem.isVerticalFadingEdgeEnabled && rolagem.verticalFadingEdgeLength > 0)

        val respostas = listOf(R.string.uso_simples, R.string.pp_casa, R.string.rec_vo, R.string.rec_criancas,
            R.string.rec_gamer, R.string.rec_aluguel).map { a.getString(it) }
        for (titulo in respostas) {
            // Procura só na lista: o título da tela guarda uma cópia da linha com foco (o mesmo texto, fora da lista).
            val texto = achar(lista) { it is TextView && (it.text.toString() == titulo || it.text.startsWith("$titulo  ·")) }
            assertNotNull("resposta \"$titulo\" não está na tela", texto)
            // Estilo.linhaOpcao: linha > coluna > título.
            val linha = (texto!!.parent as View).parent as View
            assertTrue("\"$titulo\": a linha não recebe foco", linha.isFocusable)
            linha.requestFocus()
            ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS)
            assertTrue("\"$titulo\": sem foco", linha.isFocused)

            val r = Rect().also { linha.getDrawingRect(it) }
            rolagem.offsetDescendantRectToMyCoords(linha, r)
            val topo = rolagem.scrollY
            val fundo = topo + rolagem.height
            assertTrue("\"$titulo\" com foco sai por cima da lista (${r.top} < $topo)", r.top >= topo)
            assertTrue("\"$titulo\" com foco sai por baixo da lista (${r.bottom} > $fundo)", r.bottom <= fundo)
            if (fundo < lista.height)
                assertTrue("\"$titulo\" com foco fica embaixo do degradê", r.bottom <= fundo - rolagem.verticalFadingEdgeLength)
            val pos = IntArray(2).also { linha.getLocationInWindow(it) }
            assertTrue("\"$titulo\" com foco passa da tela (${pos[1] + linha.height} > ${raiz.height})", pos[1] + linha.height <= raiz.height)
        }
        a.finish()
    }

    private fun achar(v: View, ok: (View) -> Boolean): View? {
        if (v.visibility != View.VISIBLE) return null
        if (ok(v)) return v
        if (v is ViewGroup) for (i in 0 until v.childCount) achar(v.getChildAt(i), ok)?.let { return it }
        return null
    }
}
