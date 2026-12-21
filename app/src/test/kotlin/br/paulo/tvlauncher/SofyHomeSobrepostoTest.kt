package br.paulo.tvlauncher

import br.paulo.tvlauncher.observer.SofyLessons
import br.paulo.tvlauncher.observer.SofyScreenCheck
import br.paulo.tvlauncher.observer.SofyScreenCheck.Caixa
import br.paulo.tvlauncher.observer.SofyScreenCheck.Defeito
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #1176 (Sala, v483927, 03/12/2026 03:01Z): a lição HOME_SCREEN_DEFECT dizia só "sobreposto 1". Na árvore do leitor a cruz
 * da HOME é UM nó sem filhos (o StripLayer fica fora da árvore), com a descrição do item em foco e a caixa da tela inteira
 * (MATCH x MATCH); a hora da Ilha (ou a pílula, que hoje fala por ela) cai dentro dessa caixa. Era o encavalado de toda
 * madrugada, sem nada encavalado na tela. Agora a caixa de quem só fala pelo que tem dentro não acusa o que ela contém, e a
 * lição diz quais peças (classe e lugar, sem o texto).
 */
class SofyHomeSobrepostoTest {
    /** A cruz como o leitor a vê: Button (onInitializeAccessibilityNodeInfo), só descrição, a tela toda. */
    private val cruz = Caixa("Assistir, Séries, T1 E4, 3 de 9", 0, 0, 1920, 1080, peca = "Button", soDescricao = true)
    /** A hora da Ilha na v483927 (filho de texto da pílula) e a pílula de hoje (fala pelos filhos, só descrição). */
    private val hora = Caixa("03:01", 884, 33, 1036, 75, peca = "TextView")
    private val pilula = Caixa("03:01", 806, 30, 1114, 72, peca = "LinearLayout", soDescricao = true)

    private fun home(vararg c: Caixa) = SofyScreenCheck.Tela("home", 1920, 1080, c.toList(), temFoco = true)

    @Test fun cruzDaHomeNaoEncavalaComAIlha() {
        assertEquals(emptyList<Any>(), SofyScreenCheck.conferir(home(cruz, hora)))
        assertEquals(emptyList<Any>(), SofyScreenCheck.conferir(home(cruz, pilula)))
        assertEquals("a ordem das caixas não importa", emptyList<Any>(), SofyScreenCheck.conferir(home(hora, cruz)))
    }

    @Test fun textoDeVerdadePorCimaContinuaDefeito() {
        // As mesmas caixas, mas a grande com TEXTO escrito nela: aí é encavalado (o que a régua sempre pegou).
        val texto = cruz.copy(soDescricao = false, peca = "TextView")
        assertEquals(listOf(Defeito.SOBREPOSTO), SofyScreenCheck.conferir(home(texto, hora)).map { it.defeito })
        // Só descrição, mas cobrindo a outra só em parte: continua contando.
        val parcial = pilula.copy(x1 = 950, x2 = 1200)
        assertEquals(listOf(Defeito.SOBREPOSTO), SofyScreenCheck.conferir(home(parcial, hora)).map { it.defeito })
        // Duas caixas iguais (duas views empilhadas no mesmo lugar): nenhuma "contém" a outra sendo maior.
        assertEquals(listOf(Defeito.SOBREPOSTO), SofyScreenCheck.conferir(home(pilula, pilula.copy(texto = "Rede"))).map { it.defeito })
    }

    @Test fun licaoDizQuaisPecasSemOTexto() {
        val a = SofyScreenCheck.conferir(home(Caixa("Chuva 53% em 7 h", 40, 40, 300, 100, peca = "TextView"),
            Caixa("Rede da Sala", 50, 50, 310, 110, peca = "TextView")))
        assertEquals("[TextView 40,40-300,100 × TextView 50,50-310,110]", a.single().caixa)
        val d = SofyScreenCheck.detalheHome(a)
        assertEquals("sobreposto 1: TextView 40,40-300,100×TextView 50,50-310,110", d)
        assertTrue("cabe no detalhe da lição", d.length <= SofyLessons.MAX_DETAIL)
        assertFalse("sem o texto da HOME", d.contains("Chuva") || d.contains("Sala"))
        val r = SofyScreenCheck.lugaresSemTexto(a)
        assertEquals("SOBREPOSTO [TextView 40,40-300,100 × TextView 50,50-310,110]", r)
        // Não cabe: saem os tipos, depois as classes; nunca um lugar cortado no meio pelo limite da lição.
        val medio = SofyScreenCheck.conferir(home(Caixa("a", 1000, 1000, 1500, 1060, peca = "TextView"),
            Caixa("b", 1010, 1005, 1510, 1065, peca = "TextView")))
        assertEquals("TextView 1000,1000-1500,1060×TextView 1010,1005-1510,1065", SofyScreenCheck.detalheHome(medio))
        val longo = SofyScreenCheck.conferir(home(Caixa("a", 1000, 1000, 1500, 1060, peca = "LinearLayout"),
            Caixa("b", 1010, 1005, 1510, 1065, peca = "LinearLayout")))
        assertEquals("1000,1000-1500,1060×1010,1005-1510,1065", SofyScreenCheck.detalheHome(longo))
        // Sem encavalado, só os tipos (como antes).
        assertEquals("cortado 1", SofyScreenCheck.detalheHome(SofyScreenCheck.conferir(home(Caixa("x", 1800, 40, 2100, 100)))))
    }

    @Test fun leituraDaTvMarcaPecaEDescricao() {
        // A leitura da árvore e o veredito saíram do SofyScreenCheckTv na fase 5 da G (SofyScreenTree.kt e SofyScreenVerdict.kt).
        val arvore = CodeSource.file("SofyScreenTree.kt").readText()
        val veredito = CodeSource.file("SofyScreenVerdict.kt").readText()
        assertTrue("a caixa leva a classe do nó", arvore.contains("peca = curto(n.className"))
        assertTrue("e se o nó só tem descrição", arvore.contains("soDescricao = n.text.isNullOrBlank()"))
        assertTrue("a lição da HOME diz as peças", veredito.contains("SofyLessons.Lesson.HOME_SCREEN_DEFECT, SofyScreenCheck.detalheHome(achados)"))
    }
}
