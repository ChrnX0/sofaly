package br.paulo.tvlauncher

import android.content.Context
import br.paulo.tvlauncher.panel.PainelArquivos
import br.paulo.tvlauncher.panel.PainelHttp
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors

/**
 * O lado da TV do envio de arquivo do celular (/api/arquivos/enviar -> PainelArquivos.receber): o celular falso manda
 * o corpo pelo mesmo fluxo que a rota usa. Cobre o que o app do celular promete ao usuário: chega inteiro, nunca
 * sobrescreve sem querer, não deixa lixo se a conexão cair, recusa o que não cabe e não mistura dois envios.
 * NÃO verificado aqui: a permissão "todos os arquivos" e o espaço de um disco cheio de verdade (só na TV).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class PainelReceberDoCelularTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    private lateinit var raiz: File

    @Before fun preparar() {
        raiz = Files.createTempDirectory("tv-raiz").toFile()
        File(raiz, "Download").mkdir()
        PainelArquivos.raizTeste = raiz
    }

    @After fun limpar() {
        PainelArquivos.raizTeste = null
        raiz.deleteRecursively()
    }

    private fun bytes(n: Int) = ByteArray(n) { (it * 31 + 7).toByte() }
    private fun envia(nome: String?, dados: ByteArray, pasta: String? = "Download", declarado: Long = dados.size.toLong(),
                      substituir: Boolean = false, corpo: InputStream = ByteArrayInputStream(dados)) =
        PainelArquivos.receber(ctx, pasta, nome, declarado, substituir, corpo)
    private fun codigo(bloco: () -> Unit): Int =
        try { bloco(); -1 } catch (e: PainelArquivos.Erro) { e.codigo }
    private fun lixo() = File(raiz, "Download").listFiles()!!.filter { it.name.endsWith(".parcial") }

    @Test fun arquivoGrandeChegaInteiroComOsMesmosBytes() {
        val d = bytes(3 * 1024 * 1024 + 123)   // não múltiplo do bloco de 64 KB
        val f = envia("viagem.mp4", d)
        assertEquals(File(raiz, "Download/viagem.mp4").canonicalPath, f.canonicalPath)
        assertArrayEquals(d, f.readBytes())
        assertTrue(lixo().isEmpty())
    }

    @Test fun arquivoVazioChega() {
        assertEquals(0L, envia("vazio.txt", ByteArray(0)).length())
    }

    @Test fun conexaoQueCaiNoMeioNaoDeixaArquivoNemLixo() {
        val d = bytes(500_000)
        val cai = object : InputStream() {
            var lidos = 0
            override fun read(): Int = throw UnsupportedOperationException()
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (lidos >= 200_000) throw IOException("conexão perdida")
                val n = minOf(len, 200_000 - lidos); System.arraycopy(d, lidos, b, off, n); lidos += n; return n
            }
        }
        try { envia("cortado.bin", d, corpo = cai); org.junit.Assert.fail("devia falhar") } catch (_: IOException) {}
        assertFalse(File(raiz, "Download/cortado.bin").exists())
        assertTrue(lixo().isEmpty())
    }

    @Test fun corpoMenorQueODeclaradoNaoViraArquivo() {
        try { envia("curto.bin", bytes(1000), declarado = 2000); org.junit.Assert.fail() } catch (_: IOException) {}
        assertFalse(File(raiz, "Download/curto.bin").exists()); assertTrue(lixo().isEmpty())
    }

    @Test fun corpoMaiorQueODeclaradoNaoViraArquivo() {
        try { envia("longo.bin", bytes(2000), declarado = 1000); org.junit.Assert.fail() } catch (_: IOException) {}
        assertFalse(File(raiz, "Download/longo.bin").exists()); assertTrue(lixo().isEmpty())
    }

    @Test fun naoCabeNaTvDa507ENadaEscrito() {
        val c = codigo { envia("enorme.mkv", ByteArray(0), declarado = Long.MAX_VALUE / 2) }
        assertEquals(507, c)
        assertFalse(File(raiz, "Download/enorme.mkv").exists()); assertTrue(lixo().isEmpty())
    }

    @Test fun nomeQueJaExisteDa409ESemSubstituirNaoMexe() {
        File(raiz, "Download/foto.jpg").writeText("original")
        assertEquals(409, codigo { envia("foto.jpg", bytes(10)) })
        assertEquals("original", File(raiz, "Download/foto.jpg").readText())
        assertTrue(lixo().isEmpty())
    }

    @Test fun substituirTrocaOConteudo() {
        File(raiz, "Download/foto.jpg").writeText("original")
        val d = bytes(100)
        envia("foto.jpg", d, substituir = true)
        assertArrayEquals(d, File(raiz, "Download/foto.jpg").readBytes())
    }

    @Test fun substituirNaoTrocaUmaPastaPorArquivo() {
        File(raiz, "Download/Fotos").mkdir()
        assertEquals(409, codigo { envia("Fotos", bytes(5), substituir = true) })
        assertTrue(File(raiz, "Download/Fotos").isDirectory)
    }

    @Test fun nomesRuinsDao400() {
        for (n in listOf(null, "", "..", ".", "a/b.txt", "a\\b.txt", "x\u0000y", "x".repeat(201)))
            assertEquals("nome=$n", 400, codigo { envia(n, bytes(3)) })
        assertTrue(lixo().isEmpty())
    }

    @Test fun destinoForaDaRaizOuQueNaoEPastaNaoPassa() {
        File(raiz, "Download/arq.txt").writeText("x")
        assertEquals(400, codigo { envia("a.txt", bytes(3), pasta = "../fora") })
        assertEquals(400, codigo { envia("a.txt", bytes(3), pasta = "Download/arq.txt") })
    }

    @Test fun doisEnviosDoMesmoNomeAoMesmoTempoDeixamUmSoCompleto() {
        val a = bytes(2_000_000); val b = ByteArray(2_000_000) { (it % 251).toByte() }
        val largada = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(2)
        val r = listOf(a, b).map { d -> pool.submit<Int> {
            largada.await(); codigo { envia("mesmo.bin", d) } } }
        largada.countDown()
        val codigos = r.map { it.get() }
        pool.shutdown()
        val f = File(raiz, "Download/mesmo.bin")
        // um ganha e o outro leva 409: sem "substituir", o segundo nunca troca o arquivo do primeiro
        assertEquals("códigos $codigos", listOf(-1, 409), codigos.sorted())
        assertTrue("arquivo misturado", f.readBytes().contentEquals(a) || f.readBytes().contentEquals(b))
        assertTrue(lixo().isEmpty())
    }

    @Test fun doisEnviosDeNomesDiferentesNaoSeMisturam() {
        val a = bytes(1_500_000); val b = ByteArray(1_500_000) { (it % 13).toByte() }
        val largada = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(2)
        val r = listOf("a.bin" to a, "b.bin" to b).map { (n, d) -> pool.submit { largada.await(); envia(n, d) } }
        largada.countDown(); r.forEach { it.get() }; pool.shutdown()
        assertArrayEquals(a, File(raiz, "Download/a.bin").readBytes())
        assertArrayEquals(b, File(raiz, "Download/b.bin").readBytes())
        assertTrue(lixo().isEmpty())
    }

    // Formato não suportado: "tocar na TV" só aceita vídeo/áudio da lista fechada; o resto vai como arquivo.
    @Test fun formatoSemPreviaNaoToca() {
        for (n in listOf("a.exe", "a.apk", "a.zip", "a.docx", "semextensao", "a.mp4.exe", "a."))
            assertEquals(n, null, PainelHttp.tipoPrevia(n))
        assertEquals("video/mp4", PainelHttp.tipoPrevia("A.MP4"))
    }

    @Test fun formatoDesconhecidoAindaPodeSerGuardado() {
        val f = envia("jogo.rom", bytes(50))
        assertTrue(f.exists())
    }

    @Test fun tamanhoNegativoDa400SemLerFluxo() {
        var leu = false
        val corpo = object : InputStream() {
            override fun read(): Int { leu = true; return -1 }
            override fun read(b: ByteArray, off: Int, len: Int): Int { leu = true; return -1 }
        }
        assertEquals(400, codigo { envia("neg.bin", bytes(10), declarado = -1, corpo = corpo) })
        assertFalse(leu)
        assertFalse(File(raiz, "Download/neg.bin").exists())
        assertTrue(lixo().isEmpty())
    }

    @Test fun fluxoMaiorQueDeclaradoParaAntesDeDrenar() {
        var lidos = 0
        val grande = object : InputStream() {
            override fun read(): Int = throw UnsupportedOperationException()
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (lidos >= 2 * 1024 * 1024) return -1
                val chunk = minOf(len, 64 * 1024)
                lidos += chunk
                if (lidos > 256 * 1024) throw AssertionError("leu demais: $lidos")
                java.util.Arrays.fill(b, off, off + chunk, 1.toByte())
                return chunk
            }
        }
        try {
            envia("grande.bin", ByteArray(0), declarado = 100, corpo = grande)
            org.junit.Assert.fail("devia falhar")
        } catch (_: IOException) {}
        assertFalse(File(raiz, "Download/grande.bin").exists())
        assertTrue(lixo().isEmpty())
    }

    @Test fun substituirNaoApagaPastaCriadaDuranteOEnvio() {
        val d = bytes(50)
        var enviado = 0
        val corrida = object : InputStream() {
            override fun read(): Int = throw UnsupportedOperationException()
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (enviado == 0) File(raiz, "Download/corrida").mkdir()
                if (enviado >= d.size) return -1
                val n = minOf(len, d.size - enviado)
                System.arraycopy(d, enviado, b, off, n)
                enviado += n
                return n
            }
        }
        assertEquals(409, codigo { envia("corrida", d, substituir = true, corpo = corrida) })
        assertTrue(File(raiz, "Download/corrida").isDirectory)
        assertTrue(lixo().isEmpty())
    }
}
