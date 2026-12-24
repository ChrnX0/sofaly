package br.paulo.tvlauncher.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.provider.Settings
import br.paulo.tvlauncher.Fundo
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowNetworkCapabilities

/**
 * O AdGuard da conta que cai sozinho (sem pausa) tem de voltar sozinho, e desligado não pode voltar (24/12/2026). Antes a
 * volta do DNS pulava o servidor do AdGuard ("ele tem a volta dele"), mas essa volta só existe durante uma pausa: a TV
 * ficava no Automático, sem o filtro da família, até alguém mexer. E o Desligar depois da queda deixava a marca, que
 * punha a TV de volta no servidor da conta recém-desligada.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class AdGuardQuedaVoltaTest {
    private val ctx: Context = RuntimeEnvironment.getApplication()
    private val dns get() = ctx.getSharedPreferences("dns", Context.MODE_PRIVATE)
    private val host = "abc123.d.adguard.invalid"   // .invalid: o teste nunca chega a um servidor de verdade
    private val quad9 = "dns.quad9.net"

    @Before fun prepara() {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        val caps = ShadowNetworkCapabilities.newInstance()
        shadowOf(caps).addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
        shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        @Suppress("DEPRECATION") cm.allNetworks.forEach { shadowOf(cm).setNetworkCapabilities(it, caps) }
        AdGuardStore.guardarLigacao(ctx, AdGuardDns.Ligacao("srv", "tv", host))
    }

    @After fun limpa() {
        // A volta agendada dorme até a próxima tentativa: sem cancelar, sobraria para o teste seguinte.
        Fundo.escopo.coroutineContext[Job]!!.children
            .filter { (it as? CoroutineScope)?.coroutineContext?.get(CoroutineName)?.name == "dns-volta" }.forEach { it.cancel() }
        dns.edit().clear().commit()
        AdGuardStore.esquecer(ctx)
    }

    private fun sistema(modo: String, servidor: String?) {
        Settings.Global.putString(ctx.contentResolver, "private_dns_specifier", servidor)
        Settings.Global.putString(ctx.contentResolver, "private_dns_mode", modo)
    }

    /** O estado que a rede de segurança deixa: marca de queda e a TV no Automático. */
    private fun caiu(servidor: String) {
        sistema("opportunistic", null)
        dns.edit().putString("caiu_de", servidor).remove("caiu_reserva").commit()
    }

    private fun tentativas() = dns.getInt("caiu_tentativas", 0)

    @Test fun quedaDoAdGuardSemPausaTentaVoltar() {
        caiu(host)
        Dns.voltarAoEscolhidoSeVoltou(ctx)
        assertEquals("tem de perguntar ao AdGuard se ele voltou", 1, tentativas())
    }

    @Test fun aVoltaAgendadaTambemTentaOAdGuard() {
        caiu(host)
        Dns.agendarVolta(ctx)
        val fim = System.currentTimeMillis() + 5_000
        while (tentativas() == 0 && System.currentTimeMillis() < fim) Thread.sleep(20)
        assertEquals(1, tentativas())
    }

    @Test fun duranteAPausaQuemVoltaEhAPausa() {
        caiu(host)
        AdGuardStore.guardarPausa(ctx, System.currentTimeMillis() + 60_000, Dns.Estado(Dns.Modo.AUTOMATICO, null))
        Dns.voltarAoEscolhidoSeVoltou(ctx, forcar = true)
        assertEquals(0, tentativas())
    }

    @Test fun desligarDepoisDaQuedaNaoDeixaOAdGuardVoltar() {
        AdGuardStore.guardarDnsAnterior(ctx, Dns.Estado(Dns.Modo.HOST, quad9))
        caiu(host)
        AdGuardTv.desligar(ctx)
        assertNull("a marca puxaria a TV de volta para a conta desligada", dns.getString("caiu_de", null))
        assertTrue("volta ao DNS de antes de ligar", DnsSeguro.igual(Dns.atual(ctx), Dns.Estado(Dns.Modo.HOST, quad9)))
    }

    @Test fun desligarNaoApagaAQuedaDeOutroServidor() {
        caiu(quad9)
        AdGuardTv.desligar(ctx)
        assertEquals(quad9, Dns.servidorQueCaiu(ctx))
        assertEquals(Dns.Modo.AUTOMATICO, Dns.atual(ctx).modo)
    }
}
