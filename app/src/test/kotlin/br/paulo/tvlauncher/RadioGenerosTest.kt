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
        val ing = File(res, "values/strings_radio_generos.xml").readText()
        val pt = File(res, "values-pt/strings_radio_generos.xml").readText()
        for (k in Radios.CHAVES_GENERO) {
            val linha = Regex("<string name=\"rg_$k\"[^>]*>").find(ing)?.value
            assertTrue("values sem rg_$k", linha != null)
            // Nome de gênero igual em todo idioma (Pop, Samba...) é translatable="false": só o inglês o define.
            if (!linha!!.contains("translatable=\"false\"")) assertTrue("values-pt sem rg_$k", pt.contains("name=\"rg_$k\""))
        }
    }
}
