package br.paulo.tvlauncher

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Looper
import android.provider.Settings
import br.paulo.tvlauncher.panel.AnuncioDav
import br.paulo.tvlauncher.panel.PainelVizinhos
import java.net.InetAddress
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowNsdManager

/**
 * "Outras TVs da casa" e o anúncio desta TV na rede, no NsdManager do Robolectric (24/12/2026): o nome trocado nas
 * configurações vale na hora, e uma TV que some no meio da consulta não esconde as outras.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class NeighborTvsNetworkTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val nsd: ShadowNsdManager get() = Shadow.extract(app.getSystemService(Context.NSD_SERVICE) as NsdManager)

    private fun nomear(nome: String) {
        Settings.Global.putString(app.contentResolver, "device_name", nome)
        app.contentResolver.notifyChange(Settings.Global.getUriFor("device_name"), null)
        shadowOf(Looper.getMainLooper()).idle()
    }
    private fun servico(nome: String, tipo: String = PainelVizinhos.TIPO) = NsdServiceInfo().apply { serviceName = nome; serviceType = tipo }
    private fun anunciada(nome: String) = nsd.getRegistrationListener(servico("$nome ${PainelVizinhos.idDaTv(app)}"))
    private fun buscas() = nsd.getDiscoveryListeners(PainelVizinhos.TIPO).orEmpty()
    private fun consultas(nome: String) = nsd.getResolveListeners(servico(nome)).orEmpty()
    private fun achar(nome: String) = buscas().single().onServiceFound(servico(nome))
    private fun responder(nome: String, ip: String, id: String) =
        consultas(nome).single().onServiceResolved(servico(nome).apply {
            host = InetAddress.getByName(ip); port = 8080; setAttribute("nome", nome); setAttribute("id", id)
        })
    private fun outras(): List<String> = PainelVizinhos.json(app).getJSONArray("outras").let { a -> List(a.length()) { a.getJSONObject(it).getString("nome") } }

    @Before fun ligar() { nomear("Sala"); PainelVizinhos.ligar(app) }
    @After fun desligar() { PainelVizinhos.desligar(); AnuncioDav.desligar() }

    @Test fun nomeTrocadoValeNaHora() {
        assertNotNull(anunciada("Sala"))
        nomear("Quarto")
        assertNull("o nome velho sai da rede", anunciada("Sala"))
        assertNotNull("o novo entra", anunciada("Quarto"))
        assertEquals("a busca pelas outras TVs continua a mesma", 1, buscas().size)
    }

    @Test fun painelDesligadoNaoVoltaAAnunciar() {
        PainelVizinhos.desligar()
        nomear("Quarto")
        assertNull(anunciada("Quarto"))
    }

    @Test fun tvQueNaoRespondeNaoEscondeAsOutras() {
        achar("Cozinha")   // desligada da tomada no meio: o Android nunca responde por ela
        achar("Quarto")
        shadowOf(Looper.getMainLooper()).idleFor(30, TimeUnit.SECONDS)
        responder("Quarto", "192.168.1.20", "bbbb2222")
        assertEquals(listOf("Quarto"), outras())
    }

    @Test fun tvQueSaiuDaRedeNoMeioDaConsultaNaoVolta() {
        achar("Cozinha")
        buscas().single().onServiceLost(servico("Cozinha"))
        achar("Quarto")
        consultas("Cozinha").singleOrNull()?.let { responder("Cozinha", "192.168.1.21", "cccc3333") }
        responder("Quarto", "192.168.1.20", "bbbb2222")
        assertEquals(listOf("Quarto"), outras())
    }
}
