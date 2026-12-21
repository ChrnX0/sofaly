package br.paulo.tvlauncher

import br.paulo.tvlauncher.TvDocumentsProvider.Companion.Item
import br.paulo.tvlauncher.settings.FilePickOnTv
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Escolher arquivo na TV e os caminhos que antes só existiam no painel (21/12/2026). */
class FilePickOnTvTest {
    private val raiz = DocumentIds.raiz(DocumentIds.LOCAL, DocumentIds.INTERNA)
    private fun item(nome: String, pasta: Boolean = false, tamanho: Long = 10) = Item(raiz.filho(nome), nome, pasta, tamanho, 0)

    @Test fun mostraPastasESoOsArquivosDoTipoPedido() {
        val itens = listOf(item("Viagem", pasta = true), item("a.JPG"), item("b.png"), item("notas.txt"), item("semextensao"))
        assertEquals(listOf("Viagem", "a.JPG", "b.png"), FilePickOnTv.visiveis(itens, setOf("jpg", "png")).map { it.nome })
        // Escolher onde gravar: nenhum arquivo na frente.
        assertEquals(listOf("Viagem"), FilePickOnTv.visiveis(itens, emptySet()).map { it.nome })
    }

    @Test fun nomeFicaComoOProtetorAceita() {
        assertEquals("férias 2026.jpg", FilePickOnTv.nomeAceito("férias 2026.JPG", "foto"))
        assertEquals("a_b_c.png", FilePickOnTv.nomeAceito("a(b)c.png", "foto"))
        assertEquals("foto.jpg", FilePickOnTv.nomeAceito("....jpg", "foto"))
        val longo = FilePickOnTv.nomeAceito("x".repeat(300) + ".jpeg", "foto")
        assertTrue(longo.length <= 100 && longo.endsWith(".jpeg"))
    }

    @Test fun adicionarTodosDeNovoNaoDuplica() {
        val itens = listOf(item("a(1).jpg", tamanho = 5), item("b.jpg", tamanho = 7))
        assertEquals(listOf("b.jpg"), FilePickOnTv.novos(itens, listOf("a_1_.jpg" to 5L), "foto").map { it.nome })
        // Mesmo nome com outro conteúdo é outra foto.
        assertEquals(2, FilePickOnTv.novos(itens, listOf("b.jpg" to 8L), "foto").size)
    }

    /** Descanso, foto do perfil, podcasts e acessos se resolvem na TV; os acessos só depois do PIN, como no painel. */
    @Test fun caminhosNaTv() {
        val energia = CodeSource.file("ConfigPowerTab.kt").readText()
        assertTrue("midiasNaTv(video = false" in energia && "midiasNaTv(video = true" in energia)
        assertTrue("fotoPerfilNaTv()" in CodeSource.file("ConfigAccountTab.kt").readText())
        assertTrue("pedirPinParental { acessosNaTv() }" in CodeSource.file("ConfigRemoteTab.kt").readText())
        val podcasts = CodeSource.file("PodcastsShelves.kt").readText()
        assertTrue("importarListaNaTv()" in podcasts && "exportarListaNaTv()" in podcasts)
    }

    /** O código do convite só aparece no QR: nunca no Registro do painel. */
    @Test fun codigoDoConviteNaoVaiParaORegistro() {
        val novo = CodeSource.file("PanelLive.kt").readText().substringAfter("fun PainelWeb.novoConvite(").substringBefore("\n}")
        val registro = novo.lines().single { "PainelArmazem.registrar(" in it }.substringBefore("//")
        assertFalse(registro, "codigo" in registro)
    }
}
