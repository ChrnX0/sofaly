package br.paulo.tvlauncher

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities

/**
 * A rede ativa do Android. Enxugamento da G (01/12/2026): a mesma pergunta "a rede ativa é Wi-Fi?" estava copiada em
 * 4 lugares (pareamento automático, Sofy conserta, Privilegio e a fila do shell).
 */
object ActiveNetwork {
    /** A rede que os apps usam agora é Wi-Fi (false sem rede ou se a leitura falhar). */
    fun isWifi(ctx: Context): Boolean = runCatching {
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return false
        cm.getNetworkCapabilities(cm.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
    }.getOrDefault(false)
}
