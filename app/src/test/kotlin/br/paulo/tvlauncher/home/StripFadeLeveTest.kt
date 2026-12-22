package br.paulo.tvlauncher.home

import android.app.Activity
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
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

/**
 * Peça fade_leve (HomeDrawDebug, 09/12/2026): na troca de mundo os cards, os nomes, o anel e os textos da linha esmaecem
 * sem camada fora da tela. De fábrica ligada; `EXTRAS --es o home_pecas --es desligar fade_leve` volta ao jeito antigo
 * (o A/B na Sala compara os dois no mesmo APK).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class StripFadeLeveTest {
    @After fun voltar() { HomeDrawDebug.comando(null) }

    private fun montar(): StripLayer {
        val act = Robolectric.buildActivity(Activity::class.java).setup().get()
        val strip = StripLayer(act)
        act.setContentView(strip, ViewGroup.LayoutParams(1920, 1080))
        val itens = (0 until 8).map { i -> HomeCruz.Item("app:x.$i", "App $i", "", ColorDrawable(0xFF336699.toInt() + i), abrir = {}) }
        val cats = CruzLogica.Categoria.entries.take(2).mapIndexed { i, m -> HomeCruz.Categoria(m, "Mundo $i", ColorDrawable(0), itens) }
        strip.mostrar(cats, 0, 0, focada = true, animar = false, direcao = 0)
        strip.mostrar(cats, 1, 0, focada = true, animar = true, direcao = 1)   // troca de mundo, como o ▼
        return strip
    }

    /** Os textos da linha do mundo (nome, barrinha, descrição): os filhos da linha depois do ícone. */
    private fun textosDaLinha(s: StripLayer): List<View> = (s.linhaDoMundo() as ViewGroup).let { l -> (1 until l.childCount).map { l.getChildAt(it) } }

    /** O anel do foco: a view sem contorno com a sombra mais alta (14 dp), filha direta da barra. */
    private fun anel(s: StripLayer): View = (0 until s.childCount).map { s.getChildAt(it) }.maxBy { it.elevation }

    @Test fun deFabricaSemCamada() {
        val s = montar()
        val cards = s.cardsDaTroca()
        assertTrue("tem cards", cards.isNotEmpty())
        for (v in cards + textosDaLinha(s) + anel(s)) assertFalse("${v.javaClass.simpleName} esmaece sem camada", v.getHasOverlappingRendering())
    }

    @Test fun desligadaVoltaAoJeitoAntigo() {
        HomeDrawDebug.comando("fade_leve")
        val s = montar()
        // o card (FrameLayout com placa e filhos) e o texto com sombra voltam ao padrão do Android: camada no esmaecimento
        for (v in s.cardsDaTroca() + s.descricao()) assertTrue("${v.javaClass.simpleName} com camada", v.getHasOverlappingRendering())
    }

    /** Os nomes dos mundos no trilho: os textos com o nome de um mundo, fora da linha do mundo escolhido. */
    private fun nomesDoTrilho(s: StripLayer): List<TextView> {
        fun textos(v: View): List<TextView> = when (v) {
            s.linhaDoMundo() -> emptyList()
            is TextView -> listOf(v)
            is ViewGroup -> (0 until v.childCount).flatMap { textos(v.getChildAt(it)) }
            else -> emptyList()
        }
        return textos(s).filter { it.text.startsWith("Mundo ") }
    }

    /** #714: sem a camada, as letras são redesenhadas em cada posição da animação e a RenderThread fica mais lenta a cada troca. */
    @Test fun nomesDoTrilhoAndamEmCamada() {
        val s = montar()
        val nomes = nomesDoTrilho(s)
        assertEquals("um nome por mundo", 2, nomes.size)
        for (v in nomes) assertEquals("${v.text} em camada", View.LAYER_TYPE_HARDWARE, v.layerType)
    }

    /** A camada tem o tamanho da view e corta o que sai dela: a sombra (raio + o quanto desce) cabe na folga do texto. */
    @Test fun aSombraDoNomeCabeNaCamada() {
        for (v in nomesDoTrilho(montar())) {
            assertTrue("tem sombra", v.shadowRadius > 0f)
            for (folga in listOf(v.paddingLeft, v.paddingTop, v.paddingRight)) assertTrue("folga $folga", folga >= v.shadowRadius)
            assertTrue("embaixo", v.paddingBottom >= v.shadowRadius + v.shadowDy)
        }
    }

    /** Parado, o trilho fica em pixel inteiro: a camada entre dois pixels sairia borrada. */
    @Test fun trilhoParadoEmPixelInteiro() {
        val s = montar()
        val cats = CruzLogica.Categoria.entries.take(3).mapIndexed { i, m -> HomeCruz.Categoria(m, "Mundo $i", ColorDrawable(0), emptyList()) }
        for (c in cats.indices) {
            s.mostrar(cats, c, 0, focada = true, animar = false, direcao = 0)
            val faixa = nomesDoTrilho(s).first().parent.parent as View
            assertEquals("y do mundo $c", 0f, faixa.translationY % 1f, 0f)
            assertEquals("x do mundo $c", 0f, faixa.translationX % 1f, 0f)
        }
    }

    @Test fun nomesDoTrilhoSemCamadaSoNoTeste() {
        HomeDrawDebug.comando("nomes_camada")
        assertTrue(nomesDoTrilho(montar()).all { it.layerType == View.LAYER_TYPE_NONE })
    }

    /** Os cards do mundo novo: na troca animada eles entram com alpha 0, então cardsVisiveis (alpha > 0,5) não serve. */
    private fun StripLayer.cardsDaTroca(): List<View> = (0 until childCount).map { getChildAt(it) }
        .filter { it is android.widget.FrameLayout && it.clipToOutline }
}
