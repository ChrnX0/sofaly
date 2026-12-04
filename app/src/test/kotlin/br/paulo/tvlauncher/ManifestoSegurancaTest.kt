package br.paulo.tvlauncher

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/**
 * Varredura de segurança do manifesto da TV (04/12/2026). Três travas que não deixam uma mudança futura abrir uma porta sem
 * que alguém decida de propósito:
 *  1. a lista de componentes exportados SEM permissão é fixa (cada um tem motivo; um novo quebra este teste e pede o motivo);
 *  2. os receptores do adb e os que o sistema chama seguem atrás de permissão;
 *  3. o backup do Android continua desligado, nas duas portas (nuvem e troca de aparelho).
 */
class ManifestoSegurancaTest {
    private val ANDROID = "http://schemas.android.com/apk/res/android"
    private val raiz = listOf(File("src/main"), File("app/src/main")).first { it.isDirectory }
    private val manifesto = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        .newDocumentBuilder().parse(File(raiz, "AndroidManifest.xml")).documentElement

    private val tipos = setOf("activity", "activity-alias", "service", "receiver", "provider")

    private fun componentes(): List<Element> {
        val app = manifesto.getElementsByTagName("application").item(0) as Element
        val saida = ArrayList<Element>()
        for (i in 0 until app.childNodes.length) (app.childNodes.item(i) as? Element)?.takeIf { it.tagName in tipos }?.let(saida::add)
        return saida
    }

    private fun Element.attr(n: String): String? = getAttributeNS(ANDROID, n).takeIf { it.isNotEmpty() }
    private fun Element.nome() = attr("name").orEmpty()
    private fun Element.temFiltro() = getElementsByTagName("intent-filter").length > 0

    /** Exportado de verdade: exported="true", ou filtro de intent sem o atributo (o Android antigo exporta sozinho). */
    private fun exportado(c: Element) = c.attr("exported") == "true" || (c.attr("exported") == null && c.temFiltro())

    @Test fun exportadosSemPermissaoSaoSoOsConhecidos() {
        val atual = componentes().filter { exportado(it) && it.attr("permission") == null }.map { it.nome() }.toSortedSet()
        assertEquals(
            "Componente exportado novo (ou que perdeu a permissão): confira quem pode chamar e, se for de propósito, ponha na lista com o motivo",
            ESPERADOS.toSortedSet(), atual)
    }

    @Test fun nenhumComponenteDependeDoPadraoAntigoDeExportacao() {
        val sem = componentes().filter { it.attr("exported") == null && it.temFiltro() }.map { it.nome() }
        assertTrue("exported explícito em: $sem", sem.isEmpty())
    }

    @Test fun receptoresDoAdbEDoSistemaFicamAtrasDePermissao() {
        val porNome = componentes().associateBy { it.nome() }
        for (n in listOf(".ControleShizukuAdbReceiver", ".BootReceiver", ".PareamentoReceiver", ".PlayerActivity"))
            assertEquals(n, "android.permission.DUMP", porNome.getValue(n).attr("permission"))
        assertEquals("android.permission.BIND_DEVICE_ADMIN", porNome.getValue(".AdminReceiver").attr("permission"))
        assertEquals("android.permission.BIND_NOTIFICATION_LISTENER_SERVICE", porNome.getValue(".OuvinteNotificacoes").attr("permission"))
        assertEquals("android.permission.MANAGE_DOCUMENTS", porNome.getValue(".TvDocumentsProvider").attr("permission"))
    }

    @Test fun backupDoAndroidContinuaDesligadoNasDuasPortas() {
        val app = manifesto.getElementsByTagName("application").item(0) as Element
        assertEquals("false", app.attr("allowBackup"))
        assertEquals("@xml/extracao", app.attr("dataExtractionRules"))
        assertTrue("android:debuggable não pode estar no manifesto", app.attr("debuggable") == null)
        val regras = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File(raiz, "res/xml/extracao.xml")).documentElement
        for (porta in listOf("cloud-backup", "device-transfer")) {
            val p = regras.getElementsByTagName(porta).item(0) as Element
            val excluidos = (0 until p.getElementsByTagName("exclude").length)
                .map { (p.getElementsByTagName("exclude").item(it) as Element).getAttribute("domain") }.toSet()
            assertEquals(porta, setOf("root", "file", "database", "sharedpref", "external"), excluidos)
            assertTrue("$porta não pode ter include", p.getElementsByTagName("include").length == 0)
        }
    }

    private companion object {
        /**
         * Exportados sem permissão, cada um com o motivo:
         *  - MainActivity: a HOME e o ícone do launcher. GuardarDadosActivity: o "Limpar dados" das Configurações abre esta tela.
         *  - DocumentPickerActivity: seletor de arquivos do sistema (SAF); o dono escolhe na TV o que cada app enxerga.
         *  - AlarmesActivity e TimerActivity: SET_ALARM / SET_TIMER do Assistente; app que não é de confiança passa por confirmação.
         *  - Atalhos de voz (.Avisar*, .Ampulheta, .NaoAvisar, .BomDia, .BoletimDoTempo, .Voz*): ícones de launcher que o Assistente
         *    abre pelo nome; só mostram ou disparam o que o próprio dono já pode pedir na TV.
         *  - ProvedorDhizuku e PedidoDhizukuActivity: o protocolo do Dhizuku exige exportado; nada vale sem o PIN no controle da TV
         *    (e as duas saem da versão da Play).
         *  - ExtrasProvider: só responde ao pacote Extras com o certificado que o dono autorizou (PluginsTv.permitido).
         */
        val ESPERADOS = listOf(
            ".GuardarDadosActivity", ".MainActivity", ".DocumentPickerActivity", ".AlarmesActivity", ".TimerActivity",
            ".Avisar5", ".Avisar10", ".Avisar15", ".Avisar20", ".Avisar30", ".Ampulheta", ".NaoAvisar", ".BomDia", ".BoletimDoTempo",
            ".VozDesligar30", ".VozDesligar60", ".VozNaoDesligar", ".VozDiagnostico", ".VozAgenda", ".VozCenas", ".VozFilmes",
            ".VozSeries", ".VozNaRede", ".VozCasa", ".VozBusca", ".VozMural",
            ".ProvedorDhizuku", ".PedidoDhizukuActivity", ".ExtrasProvider",
        )
    }
}
