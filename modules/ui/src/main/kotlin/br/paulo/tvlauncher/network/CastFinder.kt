package br.paulo.tvlauncher.network

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import br.paulo.tvlauncher.cast.CastDevice
import br.paulo.tvlauncher.cast.CastDevices
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Procura aparelhos Cast na rede por mDNS (`_googlecast._tcp`), por [SCAN_MS], e devolve a lista sem repetição.
 * Porquê/para quê: o botão "Enviar para outra TV" precisa saber quais TVs e Chromecasts da casa estão ligados.
 * Como: mesmo padrão do [HomeAssistantFinder] (NsdManager, um resolve por vez); a leitura dos campos e a lista são
 * lógica pura em [CastDevices] (testada). Bloqueia: chamar fora da tela principal (Fundo.rodar).
 * Não testado em aparelho real (só a parte pura tem teste de JVM).
 */
object CastFinder {
    private const val SCAN_MS = 3_000L
    private const val RESOLVE_MS = 2_000L
    private const val MAX_FOUND = 16

    @Suppress("DEPRECATION")
    fun scan(ctx: Context, selfHosts: Set<String> = emptySet()): List<CastDevice> {
        val nsd = ctx.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return emptyList()
        val found = java.util.Collections.synchronizedList(ArrayList<NsdServiceInfo>())
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(t: String) {}
            override fun onDiscoveryStopped(t: String) {}
            override fun onStartDiscoveryFailed(t: String, e: Int) {}
            override fun onStopDiscoveryFailed(t: String, e: Int) {}
            override fun onServiceLost(s: NsdServiceInfo) {}
            override fun onServiceFound(s: NsdServiceInfo) { found += s }
        }
        try { nsd.discoverServices(CastDevices.SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener) } catch (e: Exception) { return emptyList() }
        try { Thread.sleep(SCAN_MS) } catch (e: InterruptedException) { Thread.currentThread().interrupt() }   // quem chamou cancelou: devolve o aviso, a varredura segue só com o que achou
        runCatching { nsd.stopServiceDiscovery(listener) }

        val out = ArrayList<CastDevice>()
        for (s in found.toList().take(MAX_FOUND)) {   // um resolve por vez (Android antigo não aceita dois juntos)
            val done = CountDownLatch(1)
            runCatching {
                nsd.resolveService(s, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(i: NsdServiceInfo, e: Int) { done.countDown() }
                    override fun onServiceResolved(i: NsdServiceInfo) {
                        val txt = HashMap<String, String>()
                        runCatching { i.attributes.forEach { (k, v) -> if (v != null) txt[k] = v.toString(Charsets.UTF_8) } }
                        CastDevices.parse(i.serviceName ?: "", i.host?.hostAddress, i.port, txt)?.let { out += it }
                        done.countDown()
                    }
                })
            }.onFailure { done.countDown() }
            done.await(RESOLVE_MS, TimeUnit.MILLISECONDS)
        }
        return CastDevices.merge(emptyList(), out, selfHosts)
    }
}
