package br.paulo.tvlauncher.network

import android.util.Log
import br.paulo.tvlauncher.Config
import java.net.Inet4Address
import java.net.NetworkInterface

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
        if (System.currentTimeMillis() - quando < 30_000 && atual.isNotEmpty()) return atual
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
        } catch (e: Exception) { Log.w(TAG, "redes: $e") }
        cache = System.currentTimeMillis() to novas
        return novas
    }

    /** Esquece o que foi lido (o painel chama enquanto espera a rede aparecer). */
    fun forget() { cache = 0L to emptyMap() }

    fun ips(): Set<String> = networks().keys

    /** O endereço do painel para digitar no navegador (o primeiro IP da rede), ou null sem rede. */
    fun panelUrl(): String? = ips().minOrNull()?.let { "http://$it:${Config.PAINEL_PORTA}/" }
}
