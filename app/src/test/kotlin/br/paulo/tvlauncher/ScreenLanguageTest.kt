package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** Idioma trocado com a tela aberta (caça de 04/12/2026, ScreenLanguage.kt). */
class ScreenLanguageTest {
    @Test fun refazSoQuandoOIdiomaMudou() {
        assertTrue(ScreenLanguage.precisaRefazer("FilmesActivity", "pt-BR", "en-US"))
        assertFalse(ScreenLanguage.precisaRefazer("FilmesActivity", "pt-BR", "pt-BR"))
        assertFalse("tela que não passou pelo aoCriar", ScreenLanguage.precisaRefazer("FilmesActivity", null, "en-US"))
        // O player não é recriado no meio do vídeo; a HOME e a Previsão cuidam disso sozinhas.
        assertFalse(ScreenLanguage.precisaRefazer("PlayerActivity", "pt-BR", "en-US"))
        assertFalse(ScreenLanguage.precisaRefazer("MainActivity", "pt-BR", "en-US"))
    }

    private fun telasComLocaleNoConfigChanges(): Set<String> {
        val arq = listOf("src/main/AndroidManifest.xml", "app/src/main/AndroidManifest.xml").map(::File).first { it.isFile }
        val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(arq)
        val android = "http://schemas.android.com/apk/res/android"
        val nos = doc.getElementsByTagName("activity")
        return (0 until nos.length).map { nos.item(it) as org.w3c.dom.Element }
            .filter { "locale" in it.getAttributeNS(android, "configChanges").split('|') }
            .map { it.getAttributeNS(android, "name").substringAfterLast('.') }.toSet()
    }

    /**
     * Toda tela com `locale` em configChanges é refeita pelo ScreenLanguage ou se refaz sozinha (onConfigurationChanged
     * que olha o idioma). As de FORA que não se refazem são só os players, de propósito.
     */
    @Test fun todaTelaQueSeguraOIdiomaTemQuemARefaca() {
        val telas = telasComLocaleNoConfigChanges()
        assertTrue("o manifesto mudou? ${telas.size} telas", telas.size >= 10)
        val players = setOf("PlayerActivity", "PodcastPlayerActivity")
        val semNinguem = telas.filter { it in ScreenLanguage.FORA && it !in players }.filter { nome ->
            val fonte = CodeSource.file("$nome.kt").readText()
            !Regex("""override fun onConfigurationChanged""").containsMatchIn(fonte)
        }
        assertEquals("tela em FORA sem onConfigurationChanged próprio (o idioma não muda nela): $semNinguem", emptyList<String>(), semNinguem)
        val app = CodeSource.file("LauncherApp.kt").readText()
        assertTrue("LauncherApp precisa chamar ScreenLanguage.aoCriar e aoVoltar",
            "ScreenLanguage.aoCriar(a)" in app && "ScreenLanguage.aoVoltar(a)" in app)
    }
}
