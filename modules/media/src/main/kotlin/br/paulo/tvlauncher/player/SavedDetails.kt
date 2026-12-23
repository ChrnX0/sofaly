package br.paulo.tvlauncher.player

/**
 * A ficha de filme/série abre com a cópia guardada e troca pela do servidor quando ela chega (23/12/2026).
 *
 * Porquê: na Sala a ficha esperava o servidor (0,15 a 0,75 s) e mais 0,4 s pela ficha de fora, mesmo com a cópia já na TV.
 * Para quê: a sinopse e as ações aparecem no 1º desenho; a resposta igual à cópia não redesenha nada.
 * Como: Filmes e Séries perguntam aqui o que fazer com cada resposta. Sem cópia, tudo segue como antes.
 */
object SavedDetails {
    /** [info] = o que fica na tela; [failed] = o servidor não respondeu (a tela diz); [redraw] = algo mudou na tela. */
    data class Step<T>(val info: T?, val failed: Boolean, val redraw: Boolean)

    /** Chegou a resposta do servidor ([fresh], null = não respondeu) com [shown] na tela. */
    fun <T> answer(shown: T?, fresh: T?): Step<T> =
        if (fresh == null) Step(shown, failed = true, redraw = true) else Step(fresh, failed = false, redraw = fresh != shown)
}
