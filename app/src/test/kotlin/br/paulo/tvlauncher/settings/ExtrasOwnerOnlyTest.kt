package br.paulo.tvlauncher.settings

import br.paulo.tvlauncher.CodeSource
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Chaves de Extras que só agem com o Device Owner (caça 03/12/2026): a janela de atualização (setSystemUpdatePolicy) e o
 * diário de DNS (setNetworkLoggingEnabled). Sem dono o ExtrasDO.aplicar volta cedo, e a TV, o painel e a Ajuda
 * prometiam a janela das 3h às 5h e um diário que nunca enche. Agora os três dizem que precisa do dono.
 */
class ExtrasOwnerOnlyTest {
    @Test fun soAsChavesSemCaminhoSemDono() {
        assertEquals(setOf(Extras.Chave.JANELA_OTA, Extras.Chave.DIARIO_DNS), Extras.OWNER_ONLY)
        assertTrue(Extras.needsOwnerNote(Extras.Chave.JANELA_OTA, owner = false))
        assertTrue(Extras.needsOwnerNote(Extras.Chave.DIARIO_DNS, owner = false))
        assertFalse(Extras.needsOwnerNote(Extras.Chave.JANELA_OTA, owner = true))
        // Travar críticos tem o caminho pelo shell próprio (TravaSemDono): não leva o aviso.
        assertFalse(Extras.needsOwnerNote(Extras.Chave.TRAVAR_CRITICOS, owner = false))
    }

    @Test fun aChaveNasConfiguracoesAvisaSemDono() {
        val tela = CodeSource.file("ConfigExtrasRows.kt").readText()
        val funcao = tela.substringAfter("internal fun ConfigLauncherActivity.extrasDaAba(").substringBefore("\n}\n")
        assertTrue(funcao.contains("Extras.needsOwnerNote(k, TvOwner.isOwner(this))"))
        assertTrue(funcao.contains("R.string.cl_vpn_precisa_dono"))
    }

    @Test fun telaExtrasNaoDizQueNaoHaAtualizacaoSemDono() {
        val tela = CodeSource.file("ExtrasActivity.kt").readText()
        val ota = tela.lines().filter { "extras_ota_nenhuma" in it }
        assertTrue(ota.isNotEmpty())
        // Sem dono não dá para saber se há atualização: a linha diz que precisa do dono, nunca "nenhuma pendente".
        for (l in ota) assertTrue(l, l.contains("otaSemDono()") || l.contains("TvOwner.isOwner"))
        assertTrue(tela.contains("private fun otaSemDono()"))
        val diario = tela.lines().first { "linha({ getString(R.string.extras_diario_ver) }" in it }
        assertTrue(diario, diario.contains("cl_vpn_precisa_dono"))
    }

    @Test fun painelMandaQuemPrecisaDoDono() {
        val painel = CodeSource.file("PainelExtras.kt").readText().substringAfter("private fun estado(app: Context)")
        assertTrue(painel.contains(".put(\"dono\", TvOwner.isOwner(app))"))
        assertTrue(painel.contains(".put(\"soComDono\", JSONArray(Extras.OWNER_ONLY.map { it.name }))"))
    }

    /** A Ajuda (Sistema) prometia a janela das 3h às 5h sem condição; agora diz que depende do Device Owner, em toda língua. */
    @Test fun ajudaDizQueAJanelaPrecisaDoDono() {
        val res = File(CodeSource.root, "../../../../res").normalize()
        val arquivos = res.listFiles().orEmpty().filter { it.name.startsWith("values") }.map { File(it, "strings_ajuda.xml") }.filter { it.isFile }
        assertTrue(arquivos.size > 20)
        for (f in arquivos) for (nome in listOf("aj_sistema_texto", "aj_sistema_texto_play")) {
            val texto = Regex("<string name=\"$nome\">(.*?)</string>", RegexOption.DOT_MATCHES_ALL).find(f.readText())?.groupValues?.get(1) ?: continue
            val janela = texto.split("\\n\\n")[1]
            assertTrue("${f.parentFile.name}/$nome: $janela", janela.contains("Device Owner"))
        }
    }
}
