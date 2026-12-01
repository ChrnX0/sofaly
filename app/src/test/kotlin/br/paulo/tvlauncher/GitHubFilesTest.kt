package br.paulo.tvlauncher

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

/** GitHubFiles (enxugamento 13 da G): cabeçalhos, 200 obrigatório e teto do download, contra um servidor local. */
class GitHubFilesTest {
    private val servidor = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    init {
        thread(isDaemon = true) {
            while (!servidor.isClosed) {
                val s = runCatching { servidor.accept() }.getOrNull() ?: break
                s.use { c ->
                    val linhas = c.getInputStream().bufferedReader().let { r -> generateSequence { r.readLine() }.takeWhile { it.isNotEmpty() }.toList() }
                    val caminho = linhas.first().split(" ")[1]
                    fun cab(n: String) = linhas.firstOrNull { it.startsWith("$n:", true) }?.substringAfter(":")?.trim()
                    val (status, corpo) = when (caminho) {
                        "/cab" -> "200 OK" to "${cab("User-Agent")}|${cab("Accept")}".toByteArray()
                        "/apk" -> "200 OK" to ByteArray(5000) { (it % 251).toByte() }
                        else -> "404 Not Found" to ByteArray(0)
                    }
                    c.getOutputStream().apply {
                        write("HTTP/1.1 $status\r\nContent-Length: ${corpo.size}\r\nConnection: close\r\n\r\n".toByteArray()); write(corpo); flush()
                    }
                }
            }
        }
    }
    private val base = "http://127.0.0.1:${servidor.localPort}"

    @After fun parar() = servidor.close()

    @Test fun textoMandaAgenteEAcceptDoGitHub() =
        assertEquals("${Http.USER_AGENT}|application/vnd.github+json", GitHubFiles.text("$base/cab"))

    @Test fun naoDuzentosViraIOException() {
        val e = runCatching { GitHubFiles.text("$base/nada") }.exceptionOrNull()
        assertTrue(e is IOException && e.message!!.startsWith("HTTP 404"))
    }

    @Test fun baixaInteiroOuRecusaAcimaDoTeto() {
        val f = File.createTempFile("ghf", ".apk")
        try {
            GitHubFiles.download("$base/apk", f)
            assertArrayEquals(ByteArray(5000) { (it % 251).toByte() }, f.readBytes())
            GitHubFiles.download("$base/apk", f, maxBytes = 5000)   // no teto exato: passa
            assertEquals(5000L, f.length())
            assertTrue(runCatching { GitHubFiles.download("$base/apk", f, maxBytes = 4999) }.exceptionOrNull() is IOException)
        } finally { f.delete() }
    }
}
