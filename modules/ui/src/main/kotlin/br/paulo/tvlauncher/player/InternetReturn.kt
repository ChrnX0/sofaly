package br.paulo.tvlauncher.player

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.util.Log

/** Avisa quando o Android confirma a internet (de "sem" para "com"), só entre [ouvir] e [soltar]. O aviso vem fora da tela. */
class InternetReturn(private val ctx: Context, private val aoVoltar: () -> Unit) {
    private var ouvinte: ConnectivityManager.NetworkCallback? = null

    fun ouvir() {
        if (ouvinte != null) return
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return
        val novo = object : ConnectivityManager.NetworkCallback() {
            private var tinha = false
            override fun onLost(rede: Network) { tinha = false }
            override fun onCapabilitiesChanged(rede: Network, caps: NetworkCapabilities) {
                val tem = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                if (tem && !tinha) aoVoltar()
                tinha = tem
            }
        }
        runCatching { cm.registerDefaultNetworkCallback(novo) }.onSuccess { ouvinte = novo }
            .onFailure { Log.w("TvLauncher.Player", "sem aviso de rede (${it.javaClass.simpleName})") }
    }

    fun soltar() {
        val velho = ouvinte ?: return
        ouvinte = null
        runCatching { ctx.getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(velho) }
            .onFailure { Log.w("TvLauncher.Player", "aviso de rede não soltou (${it.javaClass.simpleName})") }
    }
}
