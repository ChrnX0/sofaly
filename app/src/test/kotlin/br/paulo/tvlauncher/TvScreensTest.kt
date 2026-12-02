package br.paulo.tvlauncher

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/**
 * [TvScreens] abre telas pelo nome da classe (os módulos não enxergam as Activities do :app). Um nome errado só
 * apareceria na TV, como um toque que não abre nada; este teste o pega antes: cada nome tem de ser uma Activity que
 * existe no código e está declarada no manifesto. As constantes de extra precisam bater com as das Activities.
 */
class TvScreensTest {
    // Os testes de unidade rodam com a pasta do módulo (app/) como diretório atual.
    private fun arquivo(rel: String): File = listOf("src/main/$rel", "app/src/main/$rel").map(::File).first { it.isFile }

    private fun atividadesDoManifesto(): Set<String> {
        val f = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val doc = f.newDocumentBuilder().parse(arquivo("AndroidManifest.xml"))
        val android = "http://schemas.android.com/apk/res/android"
        val nos = doc.getElementsByTagName("activity")
        return (0 until nos.length).map { (nos.item(it) as Element).getAttributeNS(android, "name") }
            .map { if (it.startsWith(".")) AppIdentity.NAMESPACE + it else it }.toSet()
    }

    @Test fun cadaTelaEhUmaActivityDeclarada() {
        val declaradas = atividadesDoManifesto()
        val campos = TvScreens::class.java.declaredFields.filter { java.lang.reflect.Modifier.isStatic(it.modifiers) && it.type == String::class.java }
            .mapNotNull { it.isAccessible = true; it.get(null) as? String }.filter { it.endsWith("Activity") }.toSet()
        assertEquals("ALL lista todas as telas", campos, TvScreens.ALL.toSet())
        for (tela in TvScreens.ALL) {
            val nome = TvScreens.className(tela)
            val classe = Class.forName(nome, false, javaClass.classLoader)
            assertTrue("$nome não é Activity", android.app.Activity::class.java.isAssignableFrom(classe))
            assertTrue("$nome não está no manifesto", nome in declaradas)
        }
    }

    @Test fun cadaReceptorEhUmBroadcastReceiverDeclarado() {
        val f = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val doc = f.newDocumentBuilder().parse(arquivo("AndroidManifest.xml"))
        val ns = "http://schemas.android.com/apk/res/android"
        val nos = doc.getElementsByTagName("receiver")
        val declarados = (0 until nos.length).map { (nos.item(it) as Element).getAttributeNS(ns, "name") }
            .map { if (it.startsWith(".")) AppIdentity.NAMESPACE + it else it }.toSet()
        for (r in TvScreens.RECEIVERS) {
            val nome = TvScreens.className(r)
            val classe = Class.forName(nome, false, javaClass.classLoader)
            assertTrue("$nome não é BroadcastReceiver", android.content.BroadcastReceiver::class.java.isAssignableFrom(classe))
            assertTrue("$nome não está no manifesto", nome in declarados)
        }
    }

    @Test fun cadaServicoEhUmServiceDeclarado() {
        val f = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val doc = f.newDocumentBuilder().parse(arquivo("AndroidManifest.xml"))
        val ns = "http://schemas.android.com/apk/res/android"
        val nos = doc.getElementsByTagName("service")
        val declarados = (0 until nos.length).map { (nos.item(it) as Element).getAttributeNS(ns, "name") }
            .map { if (it.startsWith(".")) AppIdentity.NAMESPACE + it else it }.toSet()
        for (s in TvScreens.SERVICES) {
            val nome = TvScreens.className(s)
            val classe = Class.forName(nome, false, javaClass.classLoader)
            assertTrue("$nome não é Service", android.app.Service::class.java.isAssignableFrom(classe))
            assertTrue("$nome não está no manifesto", nome in declarados)
        }
        assertEquals(OuvinteNotificacoes::class.java.name, TvNotifications.className())
    }

    @Test fun extrasBatemComAsActivities() {
        assertEquals(ConfigLauncherActivity.EXTRA_ABA, TvScreens.CONFIG_EXTRA_TAB)
        assertEquals(ConfigLauncherActivity.ABA_CONTA, TvScreens.CONFIG_TAB_ACCOUNT)
        assertEquals(ConfigLauncherActivity.ABA_REMOTO, TvScreens.CONFIG_TAB_REMOTE)
        assertEquals(ConfigLauncherActivity.ABA_AVANCADO, TvScreens.CONFIG_TAB_ADVANCED)
        assertEquals(8, TvScreens.CONFIG_TAB_ADVANCED)   // o aviso do shell abre o Avançado: era o número fixo
        assertEquals(EntrarPeloQrActivity.EXTRA_DESTINO, TvScreens.PANEL_QR_EXTRA_TARGET)
        assertEquals(EntrarPeloQrActivity.EXTRA_TITULO, TvScreens.PANEL_QR_EXTRA_TITLE)
        assertEquals(listOf("destino", "titulo"), listOf(TvScreens.PANEL_QR_EXTRA_TARGET, TvScreens.PANEL_QR_EXTRA_TITLE))
        assertEquals(RecadoVideoActivity.EXTRA_ARQUIVO, TvScreens.VIDEO_MESSAGE_EXTRA_FILE)
        assertEquals("arquivo", TvScreens.VIDEO_MESSAGE_EXTRA_FILE)
        assertEquals(PlayerActivity.EXTRA_CANAL, TvScreens.PLAYER_EXTRA_CHANNEL)
        assertEquals(ConfirmarIaActivity.EXTRA_ID, TvScreens.CONFIRM_AI_EXTRA_ID)
        assertEquals("pedido_ia", TvScreens.CONFIRM_AI_EXTRA_ID)   // vai em notificações já postadas: nunca mudar
        assertEquals(VodActivity.EXTRA_FONTE, TvScreens.VOD_EXTRA_SOURCE)
        assertEquals(VodActivity.EXTRA_TITULO, TvScreens.VOD_EXTRA_TITLE)
        assertEquals(listOf("shell", "tunel", "minutos"), listOf(SaudeAvisoActivity.EXTRA_SHELL, SaudeAvisoActivity.EXTRA_TUNEL,
            SaudeAvisoActivity.EXTRA_MINUTOS))
        // Os nomes dos extras do player vão em atalhos e notificações: nunca mudar.
        assertEquals(listOf("tipo", "fonte", "id", "ext", "titulo", "do_comeco"), listOf(TvScreens.VOD_EXTRA_TYPE,
            TvScreens.VOD_EXTRA_SOURCE, TvScreens.VOD_EXTRA_ID, TvScreens.VOD_EXTRA_EXT, TvScreens.VOD_EXTRA_TITLE, TvScreens.VOD_EXTRA_FROM_START))
    }
}
