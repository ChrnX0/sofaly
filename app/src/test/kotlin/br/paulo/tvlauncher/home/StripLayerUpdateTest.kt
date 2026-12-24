package br.paulo.tvlauncher.home

import android.app.Activity
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import br.paulo.tvlauncher.resources.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/**
 * A barra parada no mesmo mundo acompanha o que muda (24/12/2026): a etiqueta e o nome do card trocam sem sair do mundo, o
 * aviso "Não deu para abrir" devolve o texto de antes e o card que "aperta" no OK volta ao tamanho do foco, não ao de sem foco.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
class StripLayerUpdateTest {
    private lateinit var act: Activity
    private lateinit var strip: StripLayer
    private val icones = List(4) { ColorDrawable(0xFF336699.toInt() + it) }

    /** O card 1 leva [situacao] e [nome]; os objetos são novos a cada chamada, como a HOME faz a cada atualização. */
    private fun cats(nome: String = "App 1", situacao: CruzLogica.Situacao? = null) = listOf(
        HomeCruz.Categoria(CruzLogica.Categoria.entries[0], "Mundo", ColorDrawable(0), icones.mapIndexed { i, ic ->
            HomeCruz.Item("app:t.$i", if (i == 1) nome else "App $i", "Linha do $i", ic, abrir = {}, situacao = if (i == 1) situacao else null) }))

    private fun montar(inicial: List<HomeCruz.Categoria> = cats()) {
        val c = Robolectric.buildActivity(Activity::class.java).setup()
        act = c.get()
        strip = StripLayer(act)
        act.setContentView(strip, ViewGroup.LayoutParams(1920, 1080))
        c.windowFocusChanged(true)
        passar(50)
        strip.mostrar(inicial, 0, 1, focada = true, animar = false, direcao = 0)
        passar(50)
    }

    private fun passar(ms: Long) = ShadowLooper.idleMainLooper(ms, TimeUnit.MILLISECONDS)
    private fun textos(v: View): List<String> = when (v) {
        is TextView -> listOf(v.text.toString())
        is ViewGroup -> (0 until v.childCount).flatMap { textos(v.getChildAt(it)) }
        else -> emptyList()
    }
    /** Os 4 cards cabem na tela: o visível [i] é o card [i]. */
    private fun card(i: Int): View = strip.cardsVisiveis()[i]
    private fun tocando() = CruzLogica.Situacao(act.getString(R.string.cruz_canto_tocando), "Rádio", "radio")
    private fun selo() = act.getString(R.string.cruz_canto_tocando).uppercase()

    @Test fun etiquetaEntraESaiSemTrocarDeMundo() {
        montar()
        val feito = card(1)
        strip.atualizarTexto(cats(situacao = tocando()), 0)
        assertTrue("a rádio começou a tocar: o card ganha a etiqueta", selo() in textos(card(1)))
        assertSame("só a etiqueta muda: o card é o mesmo", feito, card(1))
        strip.atualizarTexto(cats(), 0)
        assertTrue("parou de tocar: a etiqueta sai", selo() !in textos(card(1)))
    }

    @Test fun etiquetaTambemMudaQuandoOutroMundoMudou() {
        montar()
        // outro mundo mudou de itens: a HomeCruz chama mostrar, com os mesmos ids neste
        strip.mostrar(cats(situacao = tocando()), 0, 1, focada = true, animar = false, direcao = 0)
        assertTrue(selo() in textos(card(1)))
    }

    @Test fun nomeNovoRefazOCard() {
        montar()
        val feito = card(1)
        strip.atualizarTexto(cats(nome = "Outro nome"), 0)
        assertNotSame("nome novo: o card é refeito", feito, card(1))
        assertTrue("Outro nome" in textos(card(1)))
        assertTrue("e fica à vista, no lugar", card(1) in strip.cardsVisiveis())
    }

    @Test fun okDevolveOTamanhoDoFoco() {
        montar()
        val k = card(1)
        val foco = k.scaleX
        assertTrue("em foco o card cresce ($foco)", foco > 1.05f)
        strip.apertar(1)
        passar(2000)
        assertEquals("depois do OK o card volta ao tamanho do foco", foco, k.scaleX, 0.01f)
        assertEquals(foco, k.scaleY, 0.01f)
    }

    @Test fun okNoMeioDoPassoNaoParaOCardNoCaminho() {
        montar()
        strip.mostrar(cats(), 0, 2, focada = true, animar = false, direcao = 0)
        val destino = card(2).translationX
        strip.mostrar(cats(), 0, 1, focada = true, animar = false, direcao = 0)
        strip.mostrar(cats(), 0, 2, focada = true, animar = true, direcao = 1)
        assertNotEquals("o passo ainda não chegou", destino, card(2).translationX, 0.5f)
        strip.apertar(2)
        passar(2000)
        assertEquals("o card chega ao lugar dele", destino, card(2).translationX, 0.5f)
    }

    @Test fun avisoDevolveOTextoDeAntes() {
        montar()
        val antes = strip.descricao().text.toString()
        strip.aviso("Não deu para abrir", 4000L)
        assertEquals("Não deu para abrir", strip.descricao().text.toString())
        passar(4100)
        assertEquals("passado o tempo, volta ao texto do card", antes, strip.descricao().text.toString())
    }

    @Test fun avisoNovoNaoTerminaComOAntigo() {
        montar()
        strip.aviso("Um", 4000L)
        passar(3000)
        strip.aviso("Dois", 4000L)
        passar(2000)
        assertEquals("o 2º aviso dura o tempo dele", "Dois", strip.descricao().text.toString())
        strip.mostrar(cats(), 0, 2, focada = true, animar = false, direcao = 0)
        assertEquals("e um passo não o apaga antes", "Dois", strip.descricao().text.toString())
    }

    @Test fun redesenhoUsaOQueChegouPorUltimo() {
        montar()
        strip.atualizarTexto(cats(situacao = tocando()), 0)
        val texto = strip.descricao().text.toString()
        // a tela mudou de tamanho: a barra refaz o último desenho
        strip.layout(0, 0, 1280, 720); passar(50)
        assertEquals("o redesenho não volta ao dado antigo", texto, strip.descricao().text.toString())
        assertTrue(selo() in textos(card(1)))
    }
}
