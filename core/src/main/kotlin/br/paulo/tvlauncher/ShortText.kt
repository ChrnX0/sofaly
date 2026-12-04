package br.paulo.tvlauncher

/**
 * Cortar texto vindo de fora sem quebrá-lo (Depuração, 04/12/2026, caça "nomes com emoji/RTL").
 *
 * `take(n)` conta unidades UTF-16, e um emoji ocupa duas: cortar no meio deixa um surrogate sozinho, que a tela mostra
 * como quadradinho, o UTF-8 vira "?" e um nome de arquivo fica com bytes que o FAT/exFAT do pendrive recusa. Um ZWJ no
 * fim (família 👨‍👩‍👧 partida) também sai. E um controle de direção sem fechamento (U+202E, o "‮") num nome de canal
 * ou de aparelho vira o RESTO da linha ao contrário: "Canal ‮ABC · 20:00" mostra a hora espelhada.
 * Puro (sem Android): `ShortTextTest`.
 */
object ShortText {
    private const val ZWJ = '‍'

    /** Controles que abrem embutimento, sobreposição ou isolamento (LRE RLE PDF LRO RLO, LRI RLI FSI PDI). As marcas
     *  simples LRM/RLM/ALM ficam: só afetam a letra ao lado e o árabe e o hebraico usam de verdade. */
    fun ehControleBidi(c: Char) = c in '‪'..'‮' || c in '⁦'..'⁩'

    /** Até [max] unidades, sem deixar meio emoji nem ZWJ pendurado no fim. */
    fun cut(s: String, max: Int): String {
        if (s.length <= max) return s
        if (max <= 0) return ""
        var fim = if (s[max - 1].isHighSurrogate() && s[max].isLowSurrogate()) max - 1 else max
        while (fim > 0 && s[fim - 1] == ZWJ) fim--
        return s.substring(0, fim)
    }

    /** Tira os controles de direção e os surrogates sem par (um "\ud83d" solto num JSON quebrado). */
    fun clean(s: String): String {
        if (s.none { ehControleBidi(it) || it.isSurrogate() }) return s
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            when {
                c.isHighSurrogate() && i + 1 < s.length && s[i + 1].isLowSurrogate() -> { sb.append(c).append(s[i + 1]); i++ }
                c.isSurrogate() || ehControleBidi(c) -> {}
                else -> sb.append(c)
            }
            i++
        }
        return sb.toString()
    }

    /** O primeiro caractere inteiro: um emoji ou uma letra fora do plano básico conta como um, não como meio. */
    fun first(s: String): String = if (s.isEmpty()) "" else s.substring(0, Character.charCount(s.codePointAt(0)))

    /** Nome vindo de fora (lista, servidor, aparelho, arquivo): limpo e cortado. */
    fun name(s: String, max: Int): String = cut(clean(s), max)
}

/** [take] que não parte emoji: troque `nome.take(80)` por `nome.takeSafe(80)` em texto que alguém vai ler. */
fun String.takeSafe(max: Int): String = ShortText.cut(this, max)
