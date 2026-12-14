package br.paulo.tvlauncher.home

import android.view.View
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.MainActivity

/**
 * A Ilha que cresce com o que chegou (a 2ª pílula por 5 s embaixo dela) e o anúncio da fila ao leitor de tela. Saiu de
 * HomeIslandUpdate.kt em 14/12/2026 sem mudar nada (só anunciarIlha passou de private a internal, porque atualizarIlha,
 * no outro arquivo, a chama).
 */

/** Ilha que cresce (como a Dynamic Island): por 5 s, embaixo da ilha, o que chegou (sem dica de teclas desde 01/12/2026). */
internal fun MainActivity.crescerIlha(e: BarraIlha.Evento) {
    val abre = botaoDoEvento(e) != null
    // Sem nada para abrir e com o texto inteiro já na pílula, a 2ª pílula só repetia a 1ª (foto da Sala 24/11/2026:
    // "Oftalmo Yoshi · 14:00" duas vezes). Ela fica para o texto cortado (…) e para o evento que abre algo.
    if (!abre && !ilhaCortada(e.texto)) return
    crescerIlhaTexto(e.texto, e.atencao)
}

/**
 * [texto] vai sair cortado (reticências) na pílula? Mede com a letra da pílula contra a largura máxima dela; chamado
 * antes de a pílula trocar de texto, por isso não dá para olhar o layout. Sem a pílula, conta como cortado.
 */
private fun MainActivity.ilhaCortada(texto: String): Boolean {
    val t = ilha.texto ?: return true
    val max = t.maxWidth.takeIf { it in 1 until Int.MAX_VALUE } ?: return true
    return t.paint.measureText(texto) > max - t.totalPaddingLeft - t.totalPaddingRight
}

internal fun MainActivity.crescerIlhaTexto(texto: String, atencao: Boolean) {
    val d = ilha.dica ?: return
    if (!homeNaFrente || !barraRecolhida) return
    d.tag = null
    d.text = texto
    d.setTextColor(if (atencao) Estilo.ATENCAO else Estilo.TEXTO)
    d.animate().cancel()
    if (semAnimacoes()) { d.alpha = 1f; d.translationY = 0f }
    else { d.translationY = -dp(6).toFloat(); d.animate().alpha(1f).translationY(0f).setDuration(br.paulo.tvlauncher.DesignTokens.MS_FAST).setInterpolator(Estilo.curva()).start() }
    ui.removeCallbacks(tarefasIlha.encolhe)
    ui.postDelayed(tarefasIlha.encolhe, BarraIlha.CRESCER_MS)
}

/**
 * O que a região viva da pílula fazia, uma vez só: a fila nova (e diferente da última dita) vira um anúncio do leitor de
 * tela. Fila vazia não anuncia (antes, a região viva lia a hora a cada minuto). Caça TalkBack lento, 02/12/2026.
 */
internal fun MainActivity.anunciarIlha(pilula: View, desc: String?) {
    if (desc == null) { ilha.anunciada = null; return }
    // Com outro app na frente não diz nada e não marca como dito: a fila fica pendente para a volta ([anunciarIlhaPendente]).
    if (desc == ilha.anunciada || !homeNaFrente) return
    ilha.anunciada = desc
    pilula.announceForAccessibility(desc)
}

/**
 * Volta para a HOME (onResume): o que chegou na Ilha com outro app na frente não foi dito; diz agora a fila de agora, se
 * ela não é a última dita.
 */
internal fun MainActivity.anunciarIlhaPendente() {
    val pilula = ilha.pilula ?: return
    anunciarIlha(pilula, pilula.contentDescription?.toString())
}
