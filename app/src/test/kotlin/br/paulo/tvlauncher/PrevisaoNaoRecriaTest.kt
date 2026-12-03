package br.paulo.tvlauncher

import android.content.pm.ActivityInfo
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/**
 * Porquê: #1177 (lição SCREEN_RECREATED da Sofy, 02/12/2026): a previsão do tempo foi destruída e recriada duas vezes em
 * 12 s. Era a única tela que fica aberta de propósito (Boletim do Tempo, Bom dia, despertador) sem `configChanges` no
 * manifesto: o controle que desconecta e volta (teclado/navegação) ou a HDMI trocando de modo recriava a tela, a previsão
 * baixava de novo e a voz falava outra vez. Para quê: a previsão segue como está quando o controle some e volta.
 * Como: o manifesto declara o mesmo que a HOME; idioma, direção e densidade a tela mesma refaz; "Tentar de novo" busca no lugar.
 */
class PrevisaoNaoRecriaTest {
    private val android = "http://schemas.android.com/apk/res/android"

    private fun manifesto(): File = listOf("src/main/AndroidManifest.xml", "app/src/main/AndroidManifest.xml").map(::File).first { it.isFile }

    private fun mudancas(): Map<String, Set<String>> {
        val f = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val nos = f.newDocumentBuilder().parse(manifesto()).getElementsByTagName("activity")
        return (0 until nos.length).map { nos.item(it) as Element }
            .associate { it.getAttributeNS(android, "name") to it.getAttributeNS(android, "configChanges").split('|').filter { c -> c.isNotEmpty() }.toSet() }
    }

    @Test fun previsaoDeclaraOMesmoQueAHome() {
        val m = mudancas()
        val home = m[".MainActivity"] ?: error("MainActivity não está no manifesto")
        val previsao = m[".PrevisaoActivity"] ?: error("PrevisaoActivity não está no manifesto")
        for (c in home) assertTrue("PrevisaoActivity não declara $c em configChanges: a tela recria quando o controle desconecta (#1177)", c in previsao)
    }

    @Test fun soIdiomaDirecaoEDensidadeRefazemATela() {
        assertTrue(PrevisaoActivity.precisaRemontar(ActivityInfo.CONFIG_LOCALE))
        assertTrue(PrevisaoActivity.precisaRemontar(ActivityInfo.CONFIG_LAYOUT_DIRECTION))
        assertTrue(PrevisaoActivity.precisaRemontar(ActivityInfo.CONFIG_DENSITY or ActivityInfo.CONFIG_SCREEN_SIZE))
        val controleEHdmi = ActivityInfo.CONFIG_KEYBOARD or ActivityInfo.CONFIG_KEYBOARD_HIDDEN or ActivityInfo.CONFIG_NAVIGATION or
            ActivityInfo.CONFIG_UI_MODE or ActivityInfo.CONFIG_SCREEN_SIZE or ActivityInfo.CONFIG_ORIENTATION
        assertFalse("controle ou HDMI não podem refazer a previsão (#1177)", PrevisaoActivity.precisaRemontar(controleEHdmi))
        assertFalse(PrevisaoActivity.precisaRemontar(0))
    }

    @Test fun tentarDeNovoNaoRecriaATela() {
        val src = CodeSource.file("PrevisaoActivity.kt").readText()
        assertTrue("o \"Tentar de novo\" busca no lugar", "setOnClickListener { recarregar() }" in src)
        assertFalse("recreateOnce só por idioma/densidade (onConfigurationChanged), não no botão (#1177)",
            Regex("""setOnClickListener \{[^}]*recreate""").containsMatchIn(src))
    }
}
