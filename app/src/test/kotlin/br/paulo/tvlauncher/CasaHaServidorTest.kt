package br.paulo.tvlauncher

import br.paulo.tvlauncher.network.CasaHA
import br.paulo.tvlauncher.telas.ChaveiroDeTeste
import com.sun.net.httpserver.HttpServer
import java.net.InetAddress
import java.net.InetSocketAddress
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
    private lateinit var servidor: HttpServer
    private val foto = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2, 3, 4)

    private val estados = """[
      {"entity_id":"light.sala","state":"on","attributes":{"friendly_name":"Luz da sala","brightness":128,"supported_color_modes":["brightness"]}},
      {"entity_id":"switch.ventilador","state":"unavailable","attributes":{"friendly_name":"Ventilador"}},
      {"entity_id":"lock.porta","state":"locked","attributes":{"friendly_name":"Fechadura"}},
      {"entity_id":"sensor.sala_temp","state":"23.46","attributes":{"friendly_name":"Temperatura","device_class":"temperature","unit_of_measurement":"°C"}},
      {"entity_id":"camera.porta","state":"idle","attributes":{"friendly_name":"Porta da frente"}}
    ]"""

    @Before fun prepara() {
        ChaveiroDeTeste.instalar(); AppContext.app = ctx
        servidor = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        servidor.createContext("/") { x ->
            val corpo = x.requestBody.readBytes().toString(Charsets.UTF_8)
            pedidos += Pedido(x.requestMethod, x.requestURI.path, x.requestHeaders.getFirst("Authorization"), corpo)
            val (tipo, bytes) = when {
                x.requestURI.path == "/api/states" -> "application/json" to estados.toByteArray()
                x.requestURI.path.startsWith("/api/camera_proxy/") -> "image/jpeg" to foto
                else -> "application/json" to "[]".toByteArray()
            }
            x.responseHeaders.add("Content-Type", tipo)
            x.sendResponseHeaders(codigo, if (codigo == 200) bytes.size.toLong() else -1)
            if (codigo == 200) x.responseBody.use { it.write(bytes) } else x.close()
        }
        servidor.start()
        assertNull(CasaHA.configurar(ctx, "http://127.0.0.1:${servidor.address.port}", token))
    }

    @After fun limpa() { servidor.stop(0); CasaHA.esquecer(ctx) }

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
        try { CasaHA.listar(ctx); fail("401 tem que dar erro") } catch (e: CasaHA.Erro) { assertTrue(e.message, e.message!!.contains("recusou o token")) }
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
