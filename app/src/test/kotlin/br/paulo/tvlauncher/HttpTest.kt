package br.paulo.tvlauncher

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayInputStream
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

class HttpTest {
    /** Servidor mínimo de teste: /ok devolve o User-Agent, /404, /grande (5000 bytes) e /pula (302 para /ok). */
    private val servidor = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    init {
        thread(isDaemon = true) {
            while (!servidor.isClosed) {
                val s = runCatching { servidor.accept() }.getOrNull() ?: break
                s.use { c ->
                    val r = c.getInputStream().bufferedReader()
                    val linhas = generateSequence { r.readLine() }.takeWhile { it.isNotEmpty() }.toList()
                    val caminho = linhas.first().split(" ")[1]
                    fun campo(n: String) = linhas.firstOrNull { it.startsWith("$n:", true) }?.substringAfter(":")?.trim()
                    val agente = campo("User-Agent")
                    val tamanho = campo("Content-Length")?.toInt() ?: 0
                    val recebido = String(CharArray(tamanho).also { r.read(it) })
                    val (cab, corpo) = when (caminho) {
                        "/eco" -> "200 OK" to "${linhas.first().substringBefore(" ")} $recebido ${campo("Content-Type")} ${campo("X-Teste")}".toByteArray()
                        "/erro" -> "500 Erro" to "detalhe".toByteArray()
                        "/laco" -> "302 Found\r\nLocation: /laco" to ByteArray(0)
                        "/fora" -> "302 Found\r\nLocation: http://127.0.0.2:1/ok" to ByteArray(0)
                        "/igual" -> "304 Not Modified" to ByteArray(0)
                        "/ok" -> "200 OK" to "olá $agente".toByteArray()
                        "/grande" -> "200 OK" to ByteArray(5000) { 'a'.code.toByte() }
                        "/pula" -> "302 Found\r\nLocation: /ok" to ByteArray(0)
                        else -> "404 Not Found" to ByteArray(0)
                    }
                    c.getOutputStream().apply {
                        write("HTTP/1.1 $cab\r\nContent-Length: ${corpo.size}\r\nConnection: close\r\n\r\n".toByteArray()); write(corpo); flush()
                    }
                }
            }
        }
    }
    private val base = "http://127.0.0.1:${servidor.localPort}"

    @After fun parar() = servidor.close()

    @Test fun textoComOAgenteDoApp() = assertEquals("olá ${Http.USER_AGENT}", Http.getText("$base/ok"))

    @Test fun outroCodigoEhNull() = assertNull(Http.getText("$base/404"))

    @Test fun tetoCortaOuRecusa() {
        assertEquals(1000, Http.getText("$base/grande", maxBytes = 1000, cut = true)!!.length)
        assertNull(Http.getText("$base/grande", maxBytes = 1000))
        assertEquals(5000, Http.getText("$base/grande", maxBytes = 5000)!!.length)   // exatamente no teto: passa
    }

    @Test fun semSeguirRedirecionamento() {
        assertNull(Http.getText("$base/pula", followRedirects = false))
        assertEquals("olá ${Http.USER_AGENT}", Http.getText("$base/pula"))
    }

    @Test fun erroDeRedeSoNoOrNull() = assertNull(Http.getTextOrNull("http://127.0.0.1:9/nada", connectMs = 500))

    @Test fun postComCorpoECabecalhos() {
        val pedido = Http.Request("$base/eco", method = "POST", body = "oi".toByteArray(), contentType = "text/plain",
            headers = mapOf("X-Teste" to "sim"))
        assertEquals("POST oi text/plain sim", Http.call(pedido) { it.text() })
    }

    @Test fun erroTrazCorpoECodigo() = assertEquals(500 to "detalhe", Http.call(Http.Request("$base/erro")) { it.code to it.text() })

    @Test fun redirecionamentoConferido() {
        val aceita = Http.Redirects.Checked(3) { it.startsWith(base) }
        assertEquals("olá ${Http.USER_AGENT}", Http.call(Http.Request("$base/pula", redirects = aceita)) { it.text() })
        val fora = runCatching { Http.call(Http.Request("$base/fora", redirects = aceita)) { it.code } }.exceptionOrNull()
        assertEquals("http://127.0.0.2:1/ok", (fora as Http.RedirectRefused).target)
        val laco = runCatching { Http.call(Http.Request("$base/laco", redirects = aceita)) { it.code } }.exceptionOrNull()
        assertEquals("redirecionamentos demais", laco?.message)
        assertEquals(304, Http.call(Http.Request("$base/igual", redirects = aceita)) { it.code })   // 304 volta para quem chamou
        assertEquals(302, Http.call(Http.Request("$base/pula", redirects = Http.Redirects.None)) { it.code })
    }

    @Test fun assinaRotaAberta() {
        val antes = RelaySign.headers
        RelaySign.headers = { m, caminho, corpo -> mapOf("X-Teste" to "$m$caminho${corpo.size}") }
        try {
            assertEquals("POST x text/plain POST/eco1", Http.call(Http.Request("$base/eco", method = "POST", body = "x".toByteArray(), contentType = "text/plain", signRelay = true)) { it.text() })
        } finally { RelaySign.headers = antes }
    }

    @Test fun trocaEntreTvs() {
        assertEquals(200 to "POST {} application/json; charset=utf-8 null", Http.exchange("$base/eco", "{}", 2000, 2000))
        assertEquals(500 to "detalhe", Http.exchange("$base/erro", null, 2000, 2000))
    }

    @Test fun lerComTeto() {
        val dez = ByteArray(10) { it.toByte() }
        assertArrayEquals(dez, Http.readLimited(ByteArrayInputStream(dez), 10, cut = false))
        assertNull(Http.readLimited(ByteArrayInputStream(dez), 9, cut = false))
        assertArrayEquals(dez.copyOf(4), Http.readLimited(ByteArrayInputStream(dez), 4, cut = true))
        assertArrayEquals(ByteArray(0), Http.readLimited(ByteArrayInputStream(ByteArray(0)), 4, cut = false))
    }
}
