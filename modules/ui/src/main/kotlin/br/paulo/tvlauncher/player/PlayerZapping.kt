package br.paulo.tvlauncher.player

import br.paulo.tvlauncher.PlayerActivity
import br.paulo.tvlauncher.resources.R
import android.view.View
import br.paulo.tvlauncher.player.PlayerDados
import br.paulo.tvlauncher.player.PlayerLista
import br.paulo.tvlauncher.player.atualizarInfo

/** Zapear (▲▼ e prévia do próximo canal) e trocar de canal pelo número digitado. Saiu do PlayerActivity (G, 03/12/2026). */

/** ▲ sobe o número do canal (como num controle de TV comum), dentro da categoria escolhida na lista. */
internal fun PlayerActivity.zapear(passo: Int, teclaEm: Long = android.os.SystemClock.elapsedRealtime()) {
    val onde = PlayerLista.listaDeZapping(visiveis, categoria, favoritos, recentes, atual)
    PlayerDados.vizinho(onde, atual, passo)?.let { sintonizar(it, teclaEm = teclaEm) }
}

internal fun PlayerActivity.previa(passo: Int) {
    if (lista.aberta || grade.aberta) return
    val onde = PlayerLista.listaDeZapping(visiveis, categoria, favoritos, recentes, atual)
    val c = PlayerDados.vizinho(onde, atual, passo) ?: return
    atualizarInfo(previa = c)
    info.visibility = View.VISIBLE
    tela.removeCallbacks(esconderInfo)
    tela.postDelayed(esconderInfo, PlayerActivity.ESCONDER_INFO_MS)
}

internal fun PlayerActivity.digitar(d: String) {
    if (digitado.length >= 5) return
    digitado += d
    numero.text = "${digitado}_"
    numero.visibility = View.VISIBLE
    tela.removeCallbacks(confirmarNumeroDepois)
    tela.postDelayed(confirmarNumeroDepois, PlayerActivity.ESPERA_NUMERO_MS)
}

internal fun PlayerActivity.confirmarNumero() {
    tela.removeCallbacks(confirmarNumeroDepois)
    val n = digitado.toIntOrNull()
    digitado = ""
    numero.visibility = View.GONE
    val c = n?.let { PlayerDados.porNumero(visiveis, it) }
    if (c != null) sintonizar(c) else if (n != null) mostrarAvisoBreve(getString(R.string.player_canal_nao_existe, n))
}
