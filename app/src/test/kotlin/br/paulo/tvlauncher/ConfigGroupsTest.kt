package br.paulo.tvlauncher

import br.paulo.tvlauncher.settings.ConfigGroups
import br.paulo.tvlauncher.settings.ExtrasAbas
import br.paulo.tvlauncher.settings.Grupo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * O mapa das Configurações por tarefa ([ConfigGroups], 15/12/2026) não pode envelhecer: toda linha que aparece hoje
 * nas abas das Configurações e toda chave dos Extras precisam de um grupo, senão some da tela nova.
 *
 * Lê o código das abas (Config*.kt e ExtrasTv.kt do :ui): cada chamada que monta uma linha (linha, linhaCelular,
 * linhaLook, linhaNumero, linhaQr, linhaCiclo, linhaDaPorta, Triple) e o primeiro R.string.X logo depois dela = o
 * título da linha. Os "_det" são a explicação, não o título; "secao" é cabeçalho, não ajuste.
 */
class ConfigGroupsTest {
    private val chamada = Regex("""\b(secao|linha|linhaCelular|linhaLook|linhaNumero|linhaQr|linhaCiclo|linhaDaPorta|Triple)\(""")
    private val recurso = Regex("""R\.string\.([a-z0-9_]+)""")

    private fun pastaDasAbas(): File {
        val f = CodeSource.file("ConfigAppearanceTab.kt")
        return f.parentFile
    }

    private fun titulosNaTela(): Set<String> {
        val pasta = pastaDasAbas()
        val arquivos = pasta.listFiles().orEmpty()
            .filter { it.isFile && ((it.name.startsWith("Config") && it.name.endsWith(".kt")) || it.name == "ExtrasTv.kt") }
        assertTrue("nenhuma aba achada em $pasta", arquivos.size >= 9)
        val nomes = mutableSetOf<String>()
        for (arq in arquivos) {
            val texto = arq.readText()
            for (m in chamada.findAll(texto)) {
                if (m.groupValues[1] == "secao") continue
                val trecho = texto.substring(m.range.last + 1, minOf(texto.length, m.range.last + 1 + 260))
                val nome = recurso.find(trecho)?.groupValues?.get(1) ?: continue
                if (nome.endsWith("_det")) continue
                nomes += nome
            }
        }
        return nomes
    }

    private fun recursosDeTexto(): Set<String> {
        val res = File(CodeSource.repo, "app/src/main/res/values")
        val nome = Regex("""<string name="([^"]+)"""")
        return res.listFiles().orEmpty().filter { it.name.startsWith("strings") && it.name.endsWith(".xml") }
            .flatMap { f -> nome.findAll(f.readText()).map { it.groupValues[1] }.toList() }.toSet()
    }

    @Test
    fun todaLinhaDasConfiguracoesTemGrupo() {
        val semGrupo = titulosNaTela() - ConfigGroups.POR_TITULO.keys - ConfigGroups.NAO_SAO_AJUSTE
        assertEquals(
            "Linhas novas nas Configurações sem grupo: ponha cada uma em ConfigGroups.POR_TITULO (ou NAO_SAO_AJUSTE, se não for ajuste)",
            emptySet<String>(), semGrupo,
        )
    }

    @Test
    fun mapaNaoGuardaLinhaQueSumiu() {
        val naTela = titulosNaTela()
        val sumiram = (ConfigGroups.POR_TITULO.keys + ConfigGroups.NAO_SAO_AJUSTE) - naTela
        assertEquals("Linhas que saíram das Configurações: tire de ConfigGroups", emptySet<String>(), sumiram)
    }

    @Test
    fun todaChaveDosExtrasTemGrupo() {
        assertEquals(
            "Chaves dos Extras sem grupo: ponha em ConfigGroups.POR_CHAVE_EXTRAS",
            ExtrasAbas.MAPA.keys, ConfigGroups.POR_CHAVE_EXTRAS.keys,
        )
    }

    @Test
    fun nomesDoMapaExistemNosTextos() {
        val existem = recursosDeTexto()
        val falta = (ConfigGroups.POR_TITULO.keys + ConfigGroups.NAO_SAO_AJUSTE) - existem
        assertEquals("Nomes sem texto em values/strings*.xml", emptySet<String>(), falta)
        val dosGrupos = listOf("cfgg_bloco_dia", "cfgg_bloco_casa", "cfgg_bloco_manut") +
            (1..11).flatMap { listOf("cfgg_g$it", "cfgg_g${it}_det") }
        assertEquals(emptySet<String>(), dosGrupos.toSet() - existem)
    }

    @Test
    fun todoGrupoTemAoMenosUmAjuste() {
        val usados = ConfigGroups.POR_TITULO.values.toSet() + ConfigGroups.POR_CHAVE_EXTRAS.values.toSet()
        assertEquals("Grupos vazios", emptySet<Grupo>(), Grupo.entries.toSet() - usados)
        assertEquals(11, Grupo.entries.size)
    }

    @Test
    fun ignoradosNaoTemGrupo() {
        assertEquals(emptySet<String>(), ConfigGroups.NAO_SAO_AJUSTE intersect ConfigGroups.POR_TITULO.keys)
    }
}
