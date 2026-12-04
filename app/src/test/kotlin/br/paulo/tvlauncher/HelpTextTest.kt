package br.paulo.tvlauncher

import br.paulo.tvlauncher.settings.HelpText
import br.paulo.tvlauncher.settings.Manual
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * O corpo da Ajuda fora do resources.arsc (04/12/2026): [HelpText] lê assets/help/<pasta>.xml e desfaz os escapes como
 * o aapt2. Na mudança, um teste com Robolectric comparou os 1.932 textos das 28 línguas (títulos, resumos e corpos)
 * com o getString do aapt2: 0 diferenças. Estes casos guardam as regras que aquela comparação exercitou.
 */
class HelpTextTest {
    private val res = listOf(File("src/main/res"), File("app/src/main/res")).first { it.isDirectory }
    private val assets = File(res.parentFile, "assets")

    @Test fun escapesComoOAapt2() {
        assertEquals("a\nb", HelpText.desfazer("""a\nb"""))
        assertEquals("it's", HelpText.desfazer("""it\'s"""))
        assertEquals("barra \\ e \"aspas\" e @ e ?", HelpText.desfazer("""barra \\ e \"aspas\" e \@ e \?"""))
        assertEquals("tab\tfim", HelpText.desfazer("""tab\tfim"""))
        assertEquals("é", HelpText.desfazer("""é"""))
    }

    @Test fun espacoEmBrancoDoArquivoViraUmEspaco() {
        assertEquals("um dois três", HelpText.desfazer("  um\n      dois \t três  "))
        assertEquals("linha\n segue", HelpText.desfazer("linha\\n\n    segue"))   // quebra escapada fica; a do arquivo vira espaço
        assertEquals("fim\n", HelpText.desfazer("fim\\n"))                         // \n no fim não é aparado
    }

    @Test fun aspasRetasGuardamOsEspacos() = assertEquals("  dois  espaços", HelpText.desfazer("\"  dois  espaços\""))

    @Test fun entidadesXml() = assertEquals("< > & \" ' é", HelpText.entidades("&lt; &gt; &amp; &quot; &apos; &#233;"))

    @Test fun lerIgnoraComentarios() {
        val m = HelpText.ler("""<resources><!-- <string name="x">velho</string> --><string name="x">a &gt; b\nc</string></resources>""")
        assertEquals(mapOf("x" to "a > b\nc"), m)
    }

    @Test fun semTraducaoValeOInglesESemNadaVazio() {
        val en = mapOf("a" to "inglês", "b" to "só inglês")
        assertEquals("português", HelpText.escolher("a", mapOf("a" to "português"), en))
        assertEquals("só inglês", HelpText.escolher("b", mapOf("a" to "português"), en))
        assertEquals("só inglês", HelpText.escolher("b", null, en))
        assertEquals("", HelpText.escolher("nada", null, en))
    }

    /**
     * Cada língua com strings_ajuda.xml tem o seu assets/help/<pasta>.xml, com os mesmos corpos do inglês, e aj_lingua
     * aponta para ele. Nenhum corpo volta para res/ (o arsc cresce de novo, e a tela leria só o de assets).
     */
    @Test fun cadaLinguaTemOsCorposEmAssets() {
        val pastas = res.listFiles { d -> File(d, "strings_ajuda.xml").isFile }!!.map { it.name }.sorted()
        assertTrue(pastas.size >= 28)
        val corpo = Regex("""aj_\w+_texto(_play)?""")
        val en = HelpText.ler(File(assets, HelpText.arquivo("values")).readText())
        val esperados = Manual.TOPICOS.map { Manual.recurso(it, Manual.Parte.TEXTO) } +
            Manual.PLAY_TEXT.map { Manual.recurso(it, Manual.Parte.TEXTO, play = true) }
        assertEquals(esperados.toSet(), en.keys)
        for (p in pastas) {
            val r = HelpText.ler(File(res, "$p/strings_ajuda.xml").readText())
            assertEquals("$p: aj_lingua", p, r["aj_lingua"])
            assertFalse("$p: corpo da Ajuda voltou para res/", r.keys.any { corpo.matches(it) })
            val f = File(assets, HelpText.arquivo(p))
            assertTrue("falta $f", f.isFile)
            val m = HelpText.ler(f.readText())
            assertEquals("$p: corpos diferentes do inglês", en.keys, m.keys)
            assertTrue("$p: corpo vazio", m.values.none { it.isBlank() })
        }
        assertTrue(CodeSource.file("AjudaActivity.kt").readText().contains("R.string.aj_lingua"))
    }
}
