package br.paulo.tvlauncher.network

import android.content.Context
import android.provider.Settings
import org.robolectric.RuntimeEnvironment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * O aviso "X não respondeu. Em uso: Y" só vale enquanto a TV segue no estado que a queda pôs (o reserva protegido ou
 * o automático). Se o DNS mudou por fora (Configurações do Android, AdGuard), o aviso velho some (Revisão, 09/12/2026;
 * reserva em 14/12/2026).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class DnsQuedaVelhaTest {
    private val ctx: Context = RuntimeEnvironment.getApplication()

    private fun sistema(modo: String, host: String?) {
        Settings.Global.putString(ctx.contentResolver, "private_dns_specifier", host)
        Settings.Global.putString(ctx.contentResolver, "private_dns_mode", modo)
    }

    private fun marcarQueda(host: String, reserva: String? = null) =
        ctx.getSharedPreferences("dns", Context.MODE_PRIVATE).edit().putString("caiu_de", host)
            .apply { if (reserva != null) putString("caiu_reserva", reserva) else remove("caiu_reserva") }.commit()

    @Test fun noAutomaticoOAvisoFica() {
        sistema("opportunistic", null)
        marcarQueda("security.cloudflare-dns.com")
        assertEquals("security.cloudflare-dns.com", Dns.servidorQueCaiu(ctx))
    }

    @Test fun telaMostraONomeAmigavelEnaoOEndereco() {
        sistema("opportunistic", null)
        marcarQueda("security.cloudflare-dns.com")
        assertEquals("Cloudflare", Dns.nomeDoServidorQueCaiu(ctx))
        assertEquals("meu.dns.exemplo", Dns.nomeAmigavel("meu.dns.exemplo"))
    }

    @Test fun dnsFixoPostoPorForaApagaOAvisoVelho() {
        marcarQueda("security.cloudflare-dns.com")
        sistema("hostname", "abc123.d.adguard-dns.com")
        assertNull(Dns.servidorQueCaiu(ctx))
        // E não volta se a pessoa depois escolher o automático por conta própria.
        sistema("opportunistic", null)
        assertNull(Dns.servidorQueCaiu(ctx))
    }

    @Test fun desligadoTambemApaga() {
        marcarQueda("dns.quad9.net")
        sistema("off", null)
        assertNull(Dns.servidorQueCaiu(ctx))
    }

    @Test fun noReservaOAvisoFicaEDizQualServidorEstaEmUso() {
        marcarQueda("security.cloudflare-dns.com", reserva = "dns.quad9.net")
        sistema("hostname", "dns.quad9.net")
        assertEquals("security.cloudflare-dns.com", Dns.servidorQueCaiu(ctx))
        val q = Dns.queda(ctx)!!
        assertEquals("Cloudflare", q.caiu)
        assertEquals("Quad9", q.emUso)
    }

    @Test fun noAutomaticoOAvisoDizAutomatico() {
        sistema("opportunistic", null)
        marcarQueda("dns.quad9.net")
        val q = Dns.queda(ctx)!!
        assertEquals("Quad9", q.caiu)
        assertEquals(ctx.getString(br.paulo.tvlauncher.resources.R.string.dns_rot_auto), q.emUso)
    }

    @Test fun reservaTrocadoPorForaApagaOAviso() {
        marcarQueda("security.cloudflare-dns.com", reserva = "dns.quad9.net")
        sistema("hostname", "abc123.d.adguard-dns.com")
        assertNull(Dns.servidorQueCaiu(ctx))
        assertNull(Dns.queda(ctx))
    }

    @Test fun marcaDeReservaComTvNoAutomaticoApaga() {
        // A queda pôs o reserva, mas a pessoa escolheu o automático depois: não é mais o estado da queda.
        marcarQueda("security.cloudflare-dns.com", reserva = "dns.quad9.net")
        sistema("opportunistic", null)
        assertNull(Dns.servidorQueCaiu(ctx))
    }

    @Test fun voltouAoEscolhidoApagaOAviso() {
        marcarQueda("security.cloudflare-dns.com", reserva = "dns.quad9.net")
        sistema("hostname", "security.cloudflare-dns.com")
        assertNull(Dns.queda(ctx))
    }
}
