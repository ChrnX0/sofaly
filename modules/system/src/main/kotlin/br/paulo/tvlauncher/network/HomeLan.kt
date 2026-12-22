package br.paulo.tvlauncher.network

import br.paulo.tvlauncher.safeSummary
import br.paulo.tvlauncher.ClockAge
import android.util.Log
import br.paulo.tvlauncher.Config
import br.paulo.tvlauncher.panel.ChecagensPainel
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.Socket

/**
 * Os IPv4 da TV na rede de casa: interfaces ligadas de Wi-Fi ou cabo (wlan*, eth*), menos túneis de VPN e o
 * Wi-Fi Direct (p2p). Recalculado no máximo a cada 30 s (o IP só muda se o roteador mudar).
 * Saiu do PainelWeb na Refatoração G (02/12/2026) para as telas e os servidores da casa fora do :app também lerem.
 */
object HomeLan {
    private const val TAG = "TvLauncher.Painel"

    /** IPv4 da TV na rede de casa -> tamanho do prefixo da sub-rede (ex.: "192.168.1.50" -> 24). */
    @Volatile private var cache: Pair<Long, Map<String, Int>> = 0L to emptyMap()

    fun networks(): Map<String, Int> {
        val (quando, atual) = cache
        if (ClockAge.of(quando) < 30_000 && atual.isNotEmpty()) return atual
        val novas = HashMap<String, Int>()
        try {
            for (ni in NetworkInterface.getNetworkInterfaces() ?: return emptyMap()) {
                if (!ni.isUp || ni.isLoopback || ni.isVirtual) continue
                val nome = ni.name.lowercase()
                if (!nome.startsWith("wlan") && !nome.startsWith("eth")) continue
                for (ia in ni.interfaceAddresses) {
                    val a = ia.address
                    if (a is Inet4Address && a.isSiteLocalAddress) novas[a.hostAddress ?: continue] = ia.networkPrefixLength.toInt()
                }
            }
        } catch (e: Exception) { Log.w(TAG, "redes: ${e.safeSummary()}") }
        cache = System.currentTimeMillis() to novas
        return novas
    }

    /** Esquece o que foi lido (o painel chama enquanto espera a rede aparecer). */
    fun forget() { cache = 0L to emptyMap() }

    fun ips(): Set<String> = networks().keys

    /** O endereço do painel para digitar no navegador (o primeiro IP da rede), ou null sem rede. */
    fun panelUrl(): String? = ips().minOrNull()?.let { "http://$it:${Config.PAINEL_PORTA}/" }

    /**
     * A conexão chegou num IP nosso de Wi-Fi/cabo (não no da VPN) e veio da MESMA sub-rede (ex.: 192.168.1.x)?
     * Recusa tudo o que vier pela VPN, de outra VLAN do roteador ou de fora da casa. A mesma conferência para o
     * painel e para os outros servidores da casa (MtpNaRede).
     */
    fun fromHome(c: Socket): Boolean {
        val local = c.localAddress as? Inet4Address ?: return false
        val remoto = c.inetAddress as? Inet4Address ?: return false
        val prefixo = networks()[local.hostAddress] ?: return false
        return !remoto.isLoopbackAddress && ChecagensPainel.mesmaRede(local.address, remoto.address, prefixo)
    }
}
