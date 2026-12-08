package br.paulo.tvlauncher.home

import android.view.KeyEvent
import br.paulo.tvlauncher.MainActivity

/**
 * Rádio na HOME (#1584, PLUI 2.26.10): com a NOSSA rádio tocando e o foco na pílula "Tocando agora", Esquerda/Direita trocam
 * para a favorita anterior/seguinte (Radios.vizinha) sem abrir a tela. Só consome a tecla nesse caso (podcast, apps de
 * terceiros, pílula sem foco e rádio sem favoritas seguem o D-pad normal). Por que: zapear de fundo como no rádio de carro.
 * Liga-se a: favoritas, OuvirServico (a mesma chamada do cartão da cruz; trocar de estação zera o atraso) e à pílula, que
 * muda de título pelo aviso da sessão. O leitor de tela ouve a estação nova (announceForAccessibility).
 */
internal fun MainActivity.zapearRadio(event: KeyEvent): Boolean {
    val passo = when (event.keyCode) { KeyEvent.KEYCODE_DPAD_LEFT -> -1; KeyEvent.KEYCODE_DPAD_RIGHT -> 1; else -> return false }
    if (!tocando.nosso || tocando.tipoNosso != "radio" || !tocando.pilula.hasFocus()) return false
    val favoritas = br.paulo.tvlauncher.listen.Radios.favoritas(this)
    val nova = br.paulo.tvlauncher.listen.Radios.vizinha(favoritas, tocando.titulo.text?.toString(), passo)
    if (favoritas.isEmpty() || nova == null) return false
    if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
        br.paulo.tvlauncher.OuvirServico.tocarRadio(this, nova)
        tocando.pilula.announceForAccessibility(getString(br.paulo.tvlauncher.resources.R.string.ra_zapear, nova.nome))
    }
    return true   // o ACTION_UP e a repetição também são engolidos: o foco não pula para o vizinho
}
