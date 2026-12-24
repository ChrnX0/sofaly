package br.paulo.tvlauncher

/**
 * Quanto tempo um aviso fica na tela (24/12/2026): o tempo pedido, mas nunca menos do que leva para ler. Desde que o
 * aviso mostra o texto inteiro, 5 s fixos não bastavam para uma frase de três linhas. Puro, testado na JVM.
 *
 * Conta: 2 s para o olho chegar ao canto + 15 letras por segundo, abaixo das 17 por segundo que as legendas de filme
 * usam para adultos (o aviso aparece de surpresa e é lido do sofá). Ideograma, kana e hangul valem por duas letras.
 */
object NoticeTime {
    private const val START_SECONDS = 2
    private const val LETTERS_PER_SECOND = 15

    fun seconds(asked: Int, title: String, text: String): Int {
        val letters = (title + text).sumOf { c: Char -> if (c in '\u3040'..'\u9FFF' || c in '\uAC00'..'\uD7AF') 2 else 1 }
        return maxOf(asked, START_SECONDS + (letters + LETTERS_PER_SECOND - 1) / LETTERS_PER_SECOND)
    }
}
