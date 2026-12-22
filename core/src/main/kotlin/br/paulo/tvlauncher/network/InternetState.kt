package br.paulo.tvlauncher.network

/**
 * (internet, rede local). Olha TODAS as redes, não só a padrão: com a VPN sempre ligada a padrão é o túnel, e a
 * validação dele nem sempre reflete a internet de baixo. Internet = alguma rede validada pelo Android.
 */
fun estadoInternet(ctx: android.content.Context): Pair<Boolean, Boolean> {
    val cm = ctx.getSystemService(android.net.ConnectivityManager::class.java) ?: return true to true
    val caps = runCatching { @Suppress("DEPRECATION") cm.allNetworks.mapNotNull { cm.getNetworkCapabilities(it) } }.getOrNull() ?: return true to true
    val internet = caps.any { it.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED) }
    val local = caps.any { it.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) || it.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET) }
    return internet to local
}
