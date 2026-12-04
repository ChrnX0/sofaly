package br.paulo.tvlauncher

import br.paulo.tvlauncher.panel.PainelArquivos
import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Gerenciador de arquivos do painel (aba Arquivos, item 294/401 do checklist): o que ele recusa e o que ele faz de
 * verdade num disco de teste. Não prova a permissão "todos os arquivos" nem o MediaScanner (só existem na TV).
 */
class PainelArquivosTest {
    private lateinit var raiz: File
    private lateinit var fora: File
    private val avisos = mutableListOf<String>()
    private val avisar: (File) -> Unit = { avisos += it.name }

    @Before fun preparar() {
        raiz = Files.createTempDirectory("tv-raiz").toFile()
        fora = Files.createTempDirectory("tv-fora").toFile()
        PainelArquivos.raizTeste = raiz
        File(raiz, "Download").mkdir()
        File(raiz, "Android").mkdir()
        File(raiz, "Download/a.txt").writeText("a")
    }

    @After fun limpar() {
        PainelArquivos.raizTeste = null
        raiz.deleteRecursively(); fora.deleteRecursively()
    }

    private fun codigo(bloco: () -> Unit): Int =
        try { bloco(); -1 } catch (e: PainelArquivos.Erro) { e.codigo }

    @Test fun caminhoComPontosOuForaDaRaizNaoPassa() {
        assertEquals(400, codigo { PainelArquivos.resolver("../x") })
        assertEquals(400, codigo { PainelArquivos.resolver("Download/../../x") })
        assertEquals(400, codigo { PainelArquivos.resolver("Android") })          // dados dos apps ficam fechados
        assertEquals(404, codigo { PainelArquivos.resolver("Download/nao-existe") })
    }

    @Test fun linkParaForaDaRaizNaoPassa() {
        File(fora, "segredo.txt").writeText("x")
        Files.createSymbolicLink(File(raiz, "Download/atalho").toPath(), fora.toPath())
        assertEquals(400, codigo { PainelArquivos.resolver("Download/atalho/segredo.txt") })
        assertEquals(400, codigo { PainelArquivos.paraBaixar("Download/atalho/segredo.txt") })
    }

    @Test fun apagarLinkParaForaEhRecusadoEODestinoFicaIntacto() {
        File(fora, "segredo.txt").writeText("x")
        Files.createSymbolicLink(File(raiz, "Download/atalho").toPath(), fora.toPath())
        assertEquals(400, codigo { PainelArquivos.apagar("Download/atalho", avisar, raiz) })
        assertTrue("o destino do link tem de continuar", File(fora, "segredo.txt").exists())
    }

    @Test fun apagarPastaComLinkParaForaNaoEntraNoLink() {
        File(fora, "segredo.txt").writeText("x")
        File(raiz, "Download/p").mkdir()
        Files.createSymbolicLink(File(raiz, "Download/p/atalho").toPath(), fora.toPath())
        PainelArquivos.apagar("Download/p", avisar, raiz)
        assertFalse(File(raiz, "Download/p").exists())
        assertTrue("apagar a pasta não pode entrar no link", File(fora, "segredo.txt").exists())
    }

    @Test fun apagarRecusaRaizEPastaPadraoMasApagaOQueTemDentro() {
        assertEquals(400, codigo { PainelArquivos.apagar("", avisar, raiz) })
        assertEquals(400, codigo { PainelArquivos.apagar("Download", avisar, raiz) })
        assertTrue(File(raiz, "Download").isDirectory)
        File(raiz, "Download/p").mkdir(); File(raiz, "Download/p/b").writeText("b")
        assertEquals(2, PainelArquivos.apagar("Download/p", avisar, raiz))   // pasta + arquivo
        assertFalse(File(raiz, "Download/p").exists())
        assertTrue(avisos.isNotEmpty())
    }

    @Test fun moverNuncaSobrescreveERenomeiaDeVerdade() {
        File(raiz, "Download/b.txt").writeText("b")
        assertEquals(409, codigo { PainelArquivos.mover("Download/a.txt", "Download", "b.txt", avisar, raiz) })
        assertEquals("a", File(raiz, "Download/a.txt").readText())
        assertEquals("b", File(raiz, "Download/b.txt").readText())
        File(raiz, "Movies").mkdir()
        val novo = PainelArquivos.mover("Download/a.txt", "Movies", "c.txt", avisar, raiz)
        assertEquals("Movies/c.txt", novo)
        assertFalse(File(raiz, "Download/a.txt").exists())
        assertEquals("a", File(raiz, "Movies/c.txt").readText())
    }

    @Test fun moverRecusaPastaParaDentroDelaMesmaEPastaDoSistema() {
        File(raiz, "Download/p/q").mkdirs()
        assertEquals(400, codigo { PainelArquivos.mover("Download/p", "Download/p/q", "p", avisar, raiz) })
        assertEquals(400, codigo { PainelArquivos.mover("Download", "", "Outro", avisar, raiz) })
        assertTrue(File(raiz, "Download/p/q").isDirectory)
        assertEquals(400, codigo { PainelArquivos.mover("Download/a.txt", "", "android", avisar, raiz) })
    }

    @Test fun soTrocarMaiusculaFunciona() {
        File(raiz, "Download/Foto.JPG").writeText("f")
        assertEquals("Download/Foto.jpg", PainelArquivos.mover("Download/Foto.JPG", "Download", "Foto.jpg", avisar, raiz))
        assertTrue(File(raiz, "Download").list()!!.contains("Foto.jpg"))
    }

    @Test fun criarPastaRecusaNomeRuimEExistente() {
        assertEquals(400, codigo { PainelArquivos.criarPasta("Download", "a/b", raiz) })
        assertEquals(400, codigo { PainelArquivos.criarPasta("Download", "..", raiz) })
        PainelArquivos.criarPasta("Download", "nova", raiz)
        assertTrue(File(raiz, "Download/nova").isDirectory)
        assertEquals(409, codigo { PainelArquivos.criarPasta("Download", "nova", raiz) })
    }

    @Test fun listarEscondeAndroidNaRaizEPoePastaAntes() {
        File(raiz, "Download/zeta").mkdir()
        val r = PainelArquivos.listar("")
        val nomes = (0 until r.getJSONArray("itens").length()).map { r.getJSONArray("itens").getJSONObject(it).getString("nome") }
        assertFalse(nomes.contains("Android"))
        assertTrue(nomes.contains("Download"))
        val d = PainelArquivos.listar("Download").getJSONArray("itens")
        assertEquals("zeta", d.getJSONObject(0).getString("nome"))   // pasta antes de arquivo
        assertEquals("a.txt", d.getJSONObject(1).getString("nome"))
    }
}
