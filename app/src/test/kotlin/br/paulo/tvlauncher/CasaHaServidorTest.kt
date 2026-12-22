package br.paulo.tvlauncher

import br.paulo.tvlauncher.network.CasaHA
import br.paulo.tvlauncher.telas.ChaveiroDeTeste
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * A Casa (Home Assistant) contra um Home Assistant de mentira (checklist 56, 179, 338, 465, 466, 568), sem a TV: token cifrado,
 * lista de aparelhos, acionar, "Indisponível", token recusado, câmera da porta e o HOME segurado abrindo a Casa. Servidor
 * HTTP de verdade em 127.0.0.1 (endereço de casa: http é aceito). Não verifiquei contra um Home Assistant real.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class CasaHaServidorTest {
    private val ctx get() = RuntimeEnvironment.getApplication()
    private val token = "aaaaaaaaaaaaaaaaaaaa.bbbbbbbbbbbbbbbbbbbb.cccccccccccccccccccc"

    private class Pedido(val metodo: String, val caminho: String, val auth: String?, val corpo: String)
    private val pedidos = CopyOnWriteArrayList<Pedido>()
    private var codigo = 200
    private lateinit var servidor: ServerSocket
    private var instalouChaveiro = false
    private val foto = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2, 3, 4)

    private val estados = """[
      {"entity_id":"light.sala","state":"on","attributes":{"friendly_name":"Luz da sala","brightness":128,"supported_color_modes":["brightness"]}},
      {"entity_id":"switch.ventilador","state":"unavailable","attributes":{"friendly_name":"Ventilador"}},
      {"entity_id":"lock.porta","state":"locked","attributes":{"friendly_name":"Fechadura"}},
      {"entity_id":"sensor.sala_temp","state":"23.46","attributes":{"friendly_name":"Temperatura","device_class":"temperature","unit_of_measurement":"°C"}},
      {"entity_id":"camera.porta","state":"idle","attributes":{"friendly_name":"Porta da frente"}}
    ]"""

    @Before fun prepara() {
        // O chaveiro de mentira é global na JVM: quem o instalou o tira no fim, senão o ServiceAccountsUnreadableTest
        // (que depende de NÃO haver chaveiro) vê um erro de decifrar em vez de "Keystore fora do ar".
        instalouChaveiro = java.security.Security.getProvider("AndroidKeyStore") == null
        ChaveiroDeTeste.instalar(); AppContext.app = ctx
        servidor = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
        Thread {
            while (!servidor.isClosed) {
                val c = try { servidor.accept() } catch (e: Exception) { break }
                try {
                    c.soTimeout = 5000
                    val ent = c.getInputStream().buffered()
                    fun linha(): String { val sb = StringBuilder(); while (true) { val b = ent.read(); if (b < 0 || b == '\n'.code) break; if (b != '\r'.code) sb.append(b.toChar()) }; return sb.toString() }
                    val pedido = linha().split(" ")
                    var auth: String? = null; var tam = 0
                    while (true) {
                        val h = linha(); if (h.isEmpty()) break
                        val (k, v) = h.split(":", limit = 2).let { it[0].trim().lowercase() to it.getOrElse(1) { "" }.trim() }
                        if (k == "authorization") auth = v
                        if (k == "content-length") tam = v.toInt()
                    }
                    val corpo = ByteArray(tam).also { var n = 0; while (n < tam) { val r = ent.read(it, n, tam - n); if (r < 0) break; n += r } }.toString(Charsets.UTF_8)
                    val caminho = pedido[1].substringBefore('?')
                    pedidos += Pedido(pedido[0], caminho, auth, corpo)
                    val (tipo, bytes) = when {
                        caminho == "/api/states" -> "application/json" to estados.toByteArray()
                        caminho.startsWith("/api/camera_proxy/") -> "image/jpeg" to foto
                        else -> "application/json" to "[]".toByteArray()
                    }
                    val sai = c.getOutputStream()
                    if (codigo == 200) {
                        sai.write("HTTP/1.1 200 OK\r\nContent-Type: $tipo\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray()); sai.write(bytes)
                    } else sai.write("HTTP/1.1 $codigo X\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                    sai.flush()
                } catch (e: Exception) { /* conexão cortada pelo teste */ } finally { runCatching { c.close() } }
            }
        }.apply { isDaemon = true }.start()
        assertNull(CasaHA.configurar(ctx, "http://127.0.0.1:${servidor.localPort}", token))
    }

    @After fun limpa() {
        servidor.close(); CasaHA.esquecer(ctx)
        if (instalouChaveiro) java.security.Security.removeProvider("AndroidKeyStore")
    }

    @Test fun tokenFicaCifradoENaoVaiParaAsPreferencias() {
        assertTrue(CasaHA.configurado(ctx))
        val todas = ctx.getSharedPreferences("casa_ha", 0).all.values.joinToString("|")
        assertFalse("o token não pode estar em claro nas preferências", todas.contains(token))
        assertEquals(token, CasaHA.tokenParaBackup(ctx))
    }

    @Test fun listaOsAparelhosComOTokenNoCabecalhoEFiltraOResto() {
        val l = CasaHA.listar(ctx)
        assertEquals("Bearer $token", pedidos.single().auth)
        assertEquals(listOf("Luz da sala", "Porta da frente", "Temperatura", "Ventilador"), l.map { it.nome })   // a fechadura (lock) não entra
        assertEquals(50, l.first { it.id == "light.sala" }.brilho)
        assertEquals("unavailable", l.first { it.id == "switch.ventilador" }.estado)
        assertFalse(CasaHA.ligado("switch", "unavailable"))
        assertTrue(l.first { it.id == "camera.porta" }.camera)
        assertNotNull(l.first { it.id == "sensor.sala_temp" }.valor)
    }

    @Test fun acionarMandaOServicoCertoSoPeloCatalogoFechado() {
        CasaHA.acionar(ctx, "light.sala", "alternar")
        CasaHA.acionar(ctx, "light.sala", "desligar")
        assertEquals(listOf("/api/services/light/toggle", "/api/services/light/turn_off"), pedidos.map { it.caminho })
        assertEquals("light.sala", JSONObject(pedidos[0].corpo).getString("entity_id"))
        pedidos.clear()
        for ((id, acao) in listOf("lock.porta" to "desligar", "light.sala" to "apagar_tudo", "scene.noite" to "alternar", "alarm_control_panel.casa" to "ligar")) {
            try { CasaHA.acionar(ctx, id, acao); fail("$id/$acao não pode passar") } catch (e: CasaHA.Erro) { /* ok */ }
        }
        assertTrue("nada recusado pode chegar ao Home Assistant", pedidos.isEmpty())
    }

    @Test fun brilhoZeroApagaEOutroValorAcendeNaPorcentagem() {
        CasaHA.ajustarBrilho(ctx, "light.sala", 0)
        CasaHA.ajustarBrilho(ctx, "light.sala", 50)
        assertEquals("/api/services/light/turn_off", pedidos[0].caminho)
        assertEquals(50, JSONObject(pedidos[1].corpo).getInt("brightness_pct"))
    }

    @Test fun tokenRecusadoViraErroClaro() {
        codigo = 401
        try { CasaHA.listar(ctx); fail("401 tem que dar erro") } catch (e: CasaHA.Erro) { assertTrue(e.message, e.message!!.contains("recusou a chave de acesso")) }
    }

    @Test fun cameraDaPortaVemPeloProxyEOutroIdNaoPassa() {
        assertTrue(foto.contentEquals(CasaHA.fotoCamera(ctx, "camera.porta")))
        assertEquals("/api/camera_proxy/camera.porta", pedidos.single().caminho)
        try { CasaHA.fotoCamera(ctx, "light.sala"); fail("só câmera") } catch (e: CasaHA.Erro) { /* ok */ }
    }

    @Test fun enderecoDeForaSoComHttpsETokenMalFormadoNaoGrava() {
        assertNull(CasaHA.enderecoValido("http://ha.exemplo.com:8123"))   // http só dentro de casa
        assertEquals("https://ha.exemplo.com:8123", CasaHA.enderecoValido("https://ha.exemplo.com:8123/"))
        assertNotNull(CasaHA.configurar(ctx, "http://127.0.0.1:8123", "curto"))
    }

    @Test fun segurarHomeAbreACasa() {
        val fonte = CodeSource.file("BotoesControle.kt").readText()
        assertTrue(fonte.contains("Home.SEGURAR_HOME_MS") && fonte.contains("abrirCasa(ctx)") && fonte.contains("CasaActivity::class.java"))
    }

    @Test fun esquecerApagaTudo() {
        CasaHA.esquecer(ctx)
        assertFalse(CasaHA.configurado(ctx)); assertNull(CasaHA.endereco(ctx))
    }
}
