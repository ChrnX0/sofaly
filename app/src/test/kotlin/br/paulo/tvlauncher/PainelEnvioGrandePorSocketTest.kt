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
import java.io.File
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Envio grande do celular por um socket de verdade (loopback): os bytes HTTP crus entram em PainelHttp.lerCabecalhos,
 * o corpo segue em fluxo (fluxoCorpo) e vai para PainelArquivos.receber, os mesmos três passos de PainelWeb.atender +
 * enviarArquivo. NÃO cobre o invólucro da rota (sessão, PIN e permissão "todos os arquivos"): ele é interno do módulo
 * :ui e não aparece para os testes do :app. A TV real é que fecha esse trecho.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class PainelEnvioGrandePorSocketTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    private lateinit var raiz: File
    private val pool = Executors.newCachedThreadPool()

    @Before fun preparar() {
        raiz = Files.createTempDirectory("tv-raiz").toFile()
        File(raiz, "Download").mkdir()
        PainelArquivos.raizTeste = raiz
    }

    @After fun limpar() {
        pool.shutdownNow()
        PainelArquivos.raizTeste = null
        raiz.deleteRecursively()
    }

    /** Uma conexão: lê o pedido como a TV lê e responde 200, ou o código do erro (como o PainelWeb faz com PainelArquivos.Erro). */
    private fun servidor(srv: ServerSocket) = pool.submit(Callable<Int> {
        srv.accept().use { c ->
            c.soTimeout = 10_000
            val req = PainelHttp.lerCabecalhos(c.getInputStream().buffered(8192))
            val codigo = try {
                PainelArquivos.receber(ctx, req.consulta["pasta"], req.consulta["nome"], req.tamanho,
                    req.consulta["substituir"] == "1", req.fluxoCorpo()); 200
            } catch (e: PainelArquivos.Erro) { e.codigo }
            catch (e: java.io.IOException) { -2 }
            if (codigo != -2) c.getOutputStream().apply { write("HTTP/1.1 $codigo X\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray()); flush() }
            codigo
        }
    })

    private fun cabecalho(nome: String, n: Long) =
        "POST /api/arquivos/enviar?pasta=Download&nome=$nome HTTP/1.1\r\nHost: tv\r\nContent-Length: $n\r\n\r\n".toByteArray()

    private fun resposta(s: Socket): Int = s.getInputStream().bufferedReader().readLine().split(' ')[1].toInt()

    @Test fun vinteMegasChegamInteirosPeloSocket() {
        val d = ByteArray(20 * 1024 * 1024 + 17) { (it * 131 + 3).toByte() }
        ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress()).use { srv ->
            val r = servidor(srv)
            Socket(srv.inetAddress, srv.localPort).use { s ->
                s.getOutputStream().apply { write(cabecalho("grande.mp4", d.size.toLong())); write(d); flush() }
                assertEquals(200, resposta(s))
            }
            assertEquals(200, r.get(30, TimeUnit.SECONDS))
        }
        assertArrayEquals(d, File(raiz, "Download/grande.mp4").readBytes())
        assertTrue(File(raiz, "Download").listFiles()!!.none { it.name.endsWith(".parcial") })
    }

    @Test fun celularQueFechaNoMeioNaoDeixaArquivoNemLixo() {
        val d = ByteArray(8 * 1024 * 1024) { it.toByte() }
        ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress()).use { srv ->
            val r = servidor(srv)
            Socket(srv.inetAddress, srv.localPort).use { s ->
                s.getOutputStream().apply { write(cabecalho("cortado.mp4", d.size.toLong())); write(d, 0, 3 * 1024 * 1024); flush() }
            }   // fecha com 3 de 8 MB enviados
            assertEquals(-2, r.get(30, TimeUnit.SECONDS))
        }
        assertFalse(File(raiz, "Download/cortado.mp4").exists())
        assertTrue(File(raiz, "Download").listFiles()!!.none { it.name.endsWith(".parcial") })
    }

    @Test fun naoCabeNaTvResponde507SemGravarNada() {
        ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress()).use { srv ->
            val r = servidor(srv)
            Socket(srv.inetAddress, srv.localPort).use { s ->
                s.getOutputStream().apply { write(cabecalho("enorme.mkv", 4_000_000_000_000_000L)); flush() }
                assertEquals(507, resposta(s))
            }
            assertEquals(507, r.get(30, TimeUnit.SECONDS))
        }
        assertEquals(0, File(raiz, "Download").listFiles()!!.size)
    }
}
