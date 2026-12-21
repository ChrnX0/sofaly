package br.paulo.tvlauncher

import android.app.Activity
import android.widget.Switch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * A linha de lista diz o nome dela ao leitor de tela e à automação (Revisão na Sala, 03/12/2026: TV ao vivo e lista de
 * canais do player vinham com o nó vazio). O nome sai dos textos à vista, na hora em que o leitor pergunta.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class RowNameTest {
    private val a = Robolectric.buildActivity(Activity::class.java).setup().get()

    @Test fun linhaComValorDizTudo() {
        val valor = Estilo.valor(a, "Fora do ar")
        val l = Estilo.linhaOpcao(a, "CNN Brasil", "Notícias", valor)
        assertEquals("CNN Brasil, Notícias, Fora do ar", l.createAccessibilityNodeInfo().contentDescription?.toString())
        // O estado chega depois (busca do canal): o nome acompanha, sem mexer na linha.
        valor.text = "No ar  ›"
        assertEquals("CNN Brasil, Notícias, No ar", l.createAccessibilityNodeInfo().contentDescription?.toString())
    }

    @Test fun setasDoGuiadoNaoSaoFaladas() {
        // Guiado: ▾ = lista de opções, ▸ = outra página; o leitor dizia o símbolo no fim do nome (Sala, 14/12/2026).
        val valor = Estilo.valor(a, "▾", seta = false)
        val l = Estilo.linhaOpcao(a, "Pendrive e armazenamento", "Ajustar no celular", valor)
        assertEquals("Pendrive e armazenamento, Ajustar no celular", l.createAccessibilityNodeInfo().contentDescription?.toString())
        valor.text = "▸"
        assertEquals("Pendrive e armazenamento, Ajustar no celular", l.createAccessibilityNodeInfo().contentDescription?.toString())
    }

    @Test fun linhaComInterruptorFicaComOPadrao() {
        val l = Estilo.linhaOpcao(a, "Ilha nos vídeos", null, Switch(a))
        assertNull(l.createAccessibilityNodeInfo().contentDescription)
    }

    @Test fun descricaoPropriaGanha() {
        val l = Estilo.linhaOpcao(a, "A", "B").apply { contentDescription = "Outro nome" }
        // Com descrição própria o nosso delegado não mexe (quem a põe no nó é o Android; o Robolectric 34 devolve null aqui).
        assertNotEquals("A, B", l.createAccessibilityNodeInfo().contentDescription?.toString())
    }

    @Test fun textoEscondidoNaoEntra() {
        val l = Estilo.linhaOpcao(a, "Globo", "Jornal Hoje")
        l.getChildAt(0).let { (it as android.view.ViewGroup).getChildAt(1).visibility = android.view.View.GONE }
        assertEquals("Globo", l.createAccessibilityNodeInfo().contentDescription?.toString())
    }
}
