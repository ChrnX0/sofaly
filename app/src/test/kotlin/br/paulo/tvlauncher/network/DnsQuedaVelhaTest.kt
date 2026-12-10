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
 * O aviso "X não respondeu, voltei para o automático" só vale enquanto a TV segue no automático que a queda pôs.
 * Se o DNS virou fixo por fora (Configurações do Android, AdGuard), o aviso velho some (Revisão, 09/12/2026).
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

    private fun marcarQueda(host: String) =
        ctx.getSharedPreferences("dns", Context.MODE_PRIVATE).edit().putString("caiu_de", host).commit()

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
}
