package br.paulo.tvlauncher

import br.paulo.tvlauncher.listen.Radios
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Rádios (caça podcasts/rádio/jogos, 10/12/2026): homônimas de estados diferentes não viram uma só, e o arquivo de
 * favoritas/recentes estragado é guardado como .estragado antes da próxima gravação (igual aos podcasts).
 */
class RadiosTrocaDeArquivoTest {
    @get:Rule val pasta = TemporaryFolder()

    private fun json(vararg itens: String) = "[" + itens.joinToString(",") + "]"
    private fun est(id: String, nome: String, url: String, estado: String? = null) =
        """{"stationuuid":"$id","name":"$nome","url_resolved":"$url","countrycode":"BR"""" +
            (if (estado != null) ""","state":"$estado"""" else "") + ""","lastcheckok":1}"""

    @Test fun homonimasDeEstadosDiferentesFicam() {
        val l = Radios.estacoes(json(
            est("a", "Nativa", "https://rs.example/n", "Rio Grande do Sul"),
            est("b", "Nativa", "https://sp.example/n", "São Paulo"),
            est("c", "Nativa", "https://rs.example/n2", "rio grande do sul ")))
        assertEquals(listOf("a", "b"), l.map { it.id })
    }

    @Test fun semEstadoContaComoMesmoLugar() {
        val l = Radios.estacoes(json(
            est("a", "Nativa", "https://rs.example/n", "Rio Grande do Sul"),
            est("b", "Nativa", "https://x.example/n"),
            est("c", "Outra", "https://x.example/o"),
            est("d", "Outra", "https://y.example/o", "São Paulo")))
        assertEquals(listOf("a", "c"), l.map { it.id })
    }

    @Test fun arquivoSemListaViraCopiaEstragada() {
        val arq = File(pasta.root, "radios.json")
        assertEquals(emptyList<Radios.Radio>(), Radios.lerParaEditar(arq))
        assertFalse(File(arq.path + ".estragado").exists())

        arq.writeText("{lixo")
        assertEquals(emptyList<Radios.Radio>(), Radios.lerParaEditar(arq))
        assertEquals("{lixo", File(arq.path + ".estragado").readText())
    }

    @Test fun arquivoBomLeSemCopia() {
        val arq = File(pasta.root, "radios.json")
        val r = Radios.Radio("u1", "Rádio A", "https://s.example/a", "BR")
        arq.writeText(Radios.paraJson(listOf(r)).toString())
        assertEquals(listOf("u1"), Radios.lerParaEditar(arq)!!.map { it.id })
        assertFalse(File(arq.path + ".estragado").exists())
    }

    @Test fun arquivoQueNaoAbreNaoVaiSerSobrescrito() {
        // Pasta no lugar do arquivo: existe, mas readText falha. null = quem edita não grava.
        val arq = pasta.newFolder("radios.json")
        assertNull(Radios.lerParaEditar(arq))
        assertTrue(arq.exists())
    }
}
