package br.paulo.tvlauncher

import br.paulo.tvlauncher.PrimeiraPergunta.Resposta
import br.paulo.tvlauncher.family.UsoTv
import br.paulo.tvlauncher.settings.Receitas
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** T3: uma pergunta só na primeira abertura, cobrindo cada menu e cada receita. */
class PrimeiraPerguntaTest {
    @Test fun cadaReceitaApareceUmaVez() {
        val rs = Resposta.values().mapNotNull { it.receita }
        assertEquals(Receitas.Receita.values().toSet(), rs.toSet())
        assertEquals(rs.size, rs.toSet().size)
    }

    @Test fun cadaMenuTemUmaRespostaSemReceita() {
        assertEquals(UsoTv.COMPLETO, Resposta.CASA.uso)
        assertEquals(UsoTv.SIMPLES, Resposta.ESSENCIAL.uso)
        assertEquals(UsoTv.CUIDA, Resposta.VO.uso)                 // a TV da vó é cuidada de longe
        assertTrue(UsoTv.values().all { u -> Resposta.values().any { it.uso == u } })
    }

    /** O nome antigo não volta nos textos que a pessoa lê (o histórico de versões fica como foi). */
    private val ruins = Regex("Modo simples|Simple mode|Modo simple\\b|Einfacher Modus|Mode simple|Modalità semplice|Простой режим|Tryb prosty|Basit mod|シンプルモード|简易模式|간단 모드|간편 모드|सरल मोड|आसान मोड|Mode sederhana|الوضع البسيط")

    @Test fun semModoSimplesNosTextos() {
        val achados = (File("src/main/res").walk() + File("src/main/assets/painel").walk())
            .filter { it.isFile && (it.extension == "xml" || it.extension == "js" || it.extension == "html") && !it.name.startsWith("strings_versoes") }
            .filter { ruins.containsMatchIn(it.readText()) }.map { it.path }.toList()
        assertTrue("nome antigo em: $achados", achados.isEmpty())
        assertFalse(CodeSource.file("BoasVindasActivity.kt").readText().contains("uso_pergunta"))
    }

    /**
     * As palavras extras da busca dos ajustes (elv_aj_kw_*, 03/12/2026) não aparecem na tela, mas também não trazem o
     * nome antigo de volta: ninguém mais lê "Modo simples" em lugar nenhum, então ninguém o procura. Sem diferença de
     * maiúscula (as palavras são escritas em minúscula) e com o "modo simples" de cada língua que não está na lista acima.
     */
    @Test fun semModoSimplesNasPalavrasDaBusca() {
        val outras = "jednoduchý režim|enkel tilstand|απλή λειτουργία|egyszerű mód|enkel modus|eenvoudige modus|mod simplu|" +
            "enkelt läge|โหมดง่าย|простий режим|chế độ đơn giản|简单模式|단순 모드"
        val ruim = Regex(ruins.pattern + "|" + outras, RegexOption.IGNORE_CASE)
        val kw = Regex("""<string name="(elv_aj_kw_[a-z_]+)"[^>]*>([^<]*)</string>""")
        val achados = File("src/main/res").listFiles()!!.filter { it.name.startsWith("values") }.flatMap { d ->
            d.listFiles()!!.filter { it.extension == "xml" }.flatMap { f ->
                kw.findAll(f.readText()).filter { ruim.containsMatchIn(it.groupValues[2]) }.map { "${d.name}/${it.groupValues[1]}: ${ruim.find(it.groupValues[2])!!.value}" }.toList()
            }
        }
        assertTrue("nome antigo nas palavras da busca: $achados", achados.isEmpty())
    }
}
