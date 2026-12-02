package br.paulo.tvlauncher

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/**
 * Porquê: quando o controle Bluetooth desconecta (ou a TV troca de teclado/navegação), o Android muda a configuração e,
 * sem declarar isso em `configChanges`, RECRIA a tela: o vídeo em tela cheia sai e a página recarrega (a queixa nº 1 do
 * BrowseHere na Play). Para quê: nossas telas de vídeo e de navegador seguem como estão quando o controle some e volta.
 * Como: o manifesto de cada uma declara teclado, navegação e o resto, como o player já faz.
 */
class TelasDeVideoNaoRecriamTest {
    private val android = "http://schemas.android.com/apk/res/android"
    private val exigidos = listOf("keyboard", "keyboardHidden", "navigation", "orientation", "screenSize", "uiMode")

    private fun manifesto(): File = listOf("src/main/AndroidManifest.xml", "app/src/main/AndroidManifest.xml").map(::File).first { it.isFile }

    @Test fun telasDeVideoTratamTrocaDeControleSemRecriar() {
        val f = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val nos = f.newDocumentBuilder().parse(manifesto()).getElementsByTagName("activity")
        val mudancas = (0 until nos.length).map { nos.item(it) as Element }
            .associate { it.getAttributeNS(android, "name") to it.getAttributeNS(android, "configChanges").split('|').toSet() }
        for (tela in listOf(".BrowserActivity", ".LiveTvActivity", ".PlayerActivity", ".VodActivity")) {
            val tem = mudancas[tela] ?: error("$tela não está no manifesto")
            for (c in exigidos) assertTrue("$tela não declara $c em configChanges: a tela recria quando o controle desconecta", c in tem)
        }
    }

    /** Abrir o navegador de fora com ele já aberto não pode subir uma segunda tela e esconder as abas: uma instância só (onNewIntent abre aba nova). */
    @Test fun navegadorTemUmaInstanciaSo() {
        val f = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val nos = f.newDocumentBuilder().parse(manifesto()).getElementsByTagName("activity")
        val tela = (0 until nos.length).map { nos.item(it) as Element }.first { it.getAttributeNS(android, "name") == ".BrowserActivity" }
        assertTrue("BrowserActivity precisa de launchMode singleTask", tela.getAttributeNS(android, "launchMode") == "singleTask")
    }

    /** A Play só oferece o launcher a TV (leanback obrigatório), sem exigir tela de toque. */
    @Test fun soAparelhoDeTvNaPlay() {
        val f = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val nos = f.newDocumentBuilder().parse(manifesto()).getElementsByTagName("uses-feature")
        val req = (0 until nos.length).map { nos.item(it) as Element }
            .associate { it.getAttributeNS(android, "name") to it.getAttributeNS(android, "required") }
        assertTrue("leanback precisa ser required=true", req["android.software.leanback"] == "true")
        assertTrue("touchscreen precisa continuar required=false (TV não tem toque)", req["android.hardware.touchscreen"] == "false")
    }
}
