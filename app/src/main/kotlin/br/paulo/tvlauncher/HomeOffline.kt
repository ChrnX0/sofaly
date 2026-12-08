package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import android.view.View
import br.paulo.tvlauncher.home.HomeAppLoader.Item
import br.paulo.tvlauncher.home.atualizarCruz
import br.paulo.tvlauncher.network.SemInternet
import br.paulo.tvlauncher.player.GravacaoDestino
import br.paulo.tvlauncher.player.MidiaArmazem

/*
 * A rede vista pela HOME (refatoração G, frente A passo 4, 02/12/2026: saiu da MainActivity só mudando de arquivo):
 * buscar o clima assim que a rede sobe no boot e a pílula "Sem internet" (ideia 88), que diz em uma linha o que
 * continua funcionando. Extensões da MainActivity no mesmo pacote.
 */

internal fun MainActivity.vigiarRedeParaClima() {
    if (semRede.vigiaRede != null) return
    val cm = getSystemService(android.net.ConnectivityManager::class.java) ?: return
    semRede.vigiaRede = object : android.net.ConnectivityManager.NetworkCallback() {
        override fun onAvailable(rede: android.net.Network) {
            // Clima fresco (< 2 min)? Entao nao precisa; senao, busca agora, fora da fila dos 5 min.
            val em = br.paulo.tvlauncher.weather.SavedWeather.savedAt(this@vigiarRedeParaClima)
            if (ClockAge.of(em) > 2 * 60_000L) ui.post { buscarClima() }
            ui.post { avaliarSemInternet() }
        }
        // Ideia 88: a internet caiu ou voltou (validação do Android) -> a pílula "Sem internet" aparece ou some.
        override fun onLost(rede: android.net.Network) { ui.post { avaliarSemInternet() } }
        override fun onCapabilitiesChanged(rede: android.net.Network, caps: android.net.NetworkCapabilities) { ui.post { avaliarSemInternet() } }
    }
    try { cm.registerDefaultNetworkCallback(semRede.vigiaRede!!) } catch (e: Exception) { semRede.vigiaRede = null }
}

/**
 * (internet, rede local). Olha TODAS as redes, não só a padrão: com a VPN sempre ligada a padrão é o túnel, e a
 * validação dele nem sempre reflete a internet de baixo. Internet = alguma rede validada pelo Android.
 */
internal fun MainActivity.estadoInternet(): Pair<Boolean, Boolean> {
    val cm = getSystemService(android.net.ConnectivityManager::class.java) ?: return true to true
    val caps = runCatching { @Suppress("DEPRECATION") cm.allNetworks.mapNotNull { cm.getNetworkCapabilities(it) } }.getOrNull() ?: return true to true
    val internet = caps.any { it.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED) }
    val local = caps.any { it.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) || it.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET) }
    return internet to local
}

internal fun MainActivity.avaliarSemInternet() {
    ui.removeCallbacks(tarefaSemInternet)
    // HOME parada = não rearma o ciclo de 60 s: o NetworkCallback pode ter deixado um post na fila depois do onPause.
    // O onResume põe homeNaFrente = true antes de chamar esta função, então a volta continua avaliando.
    if (isDestroyed || !homeNaFrente || !semRede.pronta) return
    val (internet, local) = estadoInternet()
    if (internet) {
        semRede.semInternetDesde = 0L
        if (semRede.semInternetCruz) { semRede.semInternetCruz = false; atualizarCruz() }
        if (semRede.pilula.visibility != View.GONE) {
            if (semRede.pilula.hasFocus()) focoPadrao()
            semRede.pilula.visibility = View.GONE
            atualizarAvisos()
        }
        return
    }
    // Espera um pouco: no boot e na troca de Wi-Fi o Android leva alguns segundos para validar a internet.
    val agora = android.os.SystemClock.elapsedRealtime()
    if (semRede.semInternetDesde == 0L) semRede.semInternetDesde = agora
    val falta = semRede.semInternetDesde + SemInternet.ESPERA_MS - agora
    if (falta > 0) { ui.postDelayed(tarefaSemInternet, falta); return }
    val app = applicationContext
    Fundo.rodar {
        // Fora da thread da tela: as contas de Na rede são decifradas do disco.
        val pendrive = runCatching { GravacaoDestino.pendrive(app) != null }.getOrDefault(false)
        val servidores = runCatching { MidiaArmazem.contas(app).map { it.servidor } }.getOrDefault(emptyList())
        val destino = when {
            pendrive -> "pendrive"
            runCatching { GravacaoDestino.pastaRede(app) }.getOrDefault("").isNotEmpty() -> "rede"
            else -> null
        }
        val itens = SemInternet.itens(SemInternet.Estado(local, pendrive, servidores, destino))
        val frase = SemInternet.frase(itens, getString(R.string.si_sem_internet), { getString(R.string.si_funcionam, it) },
            mapOf(SemInternet.Item.PENDRIVE to getString(R.string.si_pendrive),
                SemInternet.Item.NA_REDE to getString(R.string.home_card_rede),
                SemInternet.Item.GRAVACOES to getString(R.string.grv_tela)))
        ui.post {
            if (isDestroyed || estadoInternet().first) return@post
            // A mesma frase de 1 min atrás não é texto novo (cada setText avisa o leitor de tela).
            if (semRede.txt.text.toString() != frase) semRede.txt.text = frase
            semRede.pilula.visibility = View.VISIBLE
            if (!semRede.semInternetCruz) { semRede.semInternetCruz = true; atualizarCruz() }
            atualizarAvisos()
        }
    }
    ui.postDelayed(tarefaSemInternet, 60_000L)   // pendrive ligado ou tirado muda a frase
}

internal fun MainActivity.pararVigiaRede() {
    val cm = getSystemService(android.net.ConnectivityManager::class.java)
    semRede.vigiaRede?.let { try { cm?.unregisterNetworkCallback(it) } catch (e: Exception) {} }
    semRede.vigiaRede = null
}
