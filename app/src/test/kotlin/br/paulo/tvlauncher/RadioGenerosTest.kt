package br.paulo.tvlauncher

import br.paulo.tvlauncher.listen.Radios
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Gêneros das rádios com texto traduzido (issue #1599): a tag do catálogo vira chave; a busca segue com a tag original. */
class RadioGenerosTest {
    private val res = listOf(File("src/main/res"), File("app/src/main/res")).first { it.isDirectory }

    @Test fun tagsDoCatalogoViramChave() {
        assertEquals("news", Radios.chaveGenero("News"))
        assertEquals("news", Radios.chaveGenero("notícias"))
        assertEquals("forro", Radios.chaveGenero("Forró"))
        assertEquals("hiphop", Radios.chaveGenero("hip-hop"))
        assertEquals("80s", Radios.chaveGenero("80s"))
        assertNull(Radios.chaveGenero("regional mexicano"))
    }

    @Test fun todoGeneroDaPrateleiraTemChave() {
        for (g in Radios.GENEROS) assertEquals(g, Radios.chaveGenero(g))
    }

    @Test fun todaChaveTemTextoNoInglesEnoPortugues() {
        for (pasta in listOf("values", "values-pt")) {
            val xml = File(res, "$pasta/strings_radio_generos.xml").readText()
            for (k in Radios.CHAVES_GENERO) assertTrue("$pasta sem rg_$k", xml.contains("name=\"rg_$k\""))
        }
    }
}
