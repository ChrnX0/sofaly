package br.paulo.tvlauncher.observer

/**
 * O que a IA do dono pode ler da tela (04/12/2026, decisão da coordenação: "tire os títulos da agenda do texto que vai
 * para a IA, e mascare também nomes de contatos e de pessoas"). Antes, o revisor noturno mandava ao provedor até 80
 * linhas de cada tela como a TV as mostra, e isso inclui títulos de compromissos, nomes de pessoas da casa, de contatos,
 * de despertadores e o que se assiste. Pura: SofyPrivacyTest.
 *
 * Regra: só sai o que é do APP. Uma linha igual a um texto do próprio app vai como está; num texto com "%s"/"%d" as partes
 * fixas passam e o argumento é mascarado; em qualquer outra linha, cada palavra vira [MASK], menos placeholders de defeito ("null", "NaN")
 * e unidades ("h", "min", "km"). Números, horas, datas e sinais ficam: é com eles que a IA acha "498783 h" ou "130%".
 * Limite, dito de propósito: a decisão é por LINHA, pelo vocabulário do app, e não por reconhecer nomes. Uma linha que
 * o app monta sozinho sem um texto dos recursos (ex.: "14:30 · Dentista") perde as palavras mesmo as do app; é o preço
 * de nunca deixar passar um título. A revisão fica só com números, horas, datas e estrutura nessas linhas.
 */
object SofyPrivacy {
    const val MASK = "▢"

    /** Palavras que a IA precisa ver para achar defeito: placeholders de código e unidades. */
    private val KEEP = setOf("null", "nan", "undefined", "infinity", "error", "true", "false", "none", "http", "https",
        "h", "c", "f", "x", "min", "s", "ms", "km", "kmh", "mph", "mm", "cm", "m", "kb", "mb", "gb", "tb", "hpa", "uv", "am", "pm", "fps", "hz", "db",
        "dbm", "kbps", "mbps", "gbps", "ghz")

    private val FORMAT = Regex("%(?:\\d+\\$)?[-#+ 0,(]*\\d*(?:\\.\\d+)?[a-zA-Z%]")
    private val WORD = Regex("\\p{L}[\\p{L}\\p{M}]*")
    /** Endereço da rede da casa (IPv4, MAC, IPv6): some inteiro, antes das palavras. Hora com segundos (16:14:05) fica. */
    private val ADDRESS = Regex("(?<!\\d)\\d{1,3}(?:\\.\\d{1,3}){3}(?!\\d)|(?<![0-9a-fA-F:-])(?:(?:[0-9a-fA-F]{2}[:-]){5}[0-9a-fA-F]{2}|" +
        "(?:[0-9a-fA-F]{1,4}:){3,7}[0-9a-fA-F]{0,4}(?::[0-9a-fA-F]{1,4})*|(?:[0-9a-fA-F]{1,4}:){1,6}(?::[0-9a-fA-F]{1,4}){1,6})")
    private val RUN = Regex("$MASK(?:[\\s'’·,.-]+$MASK)+")

    /** Um texto do app com argumentos ("Hoje, %s"): as partes fixas passam, o que entra no lugar do argumento é mascarado. */
    internal class Template(val literals: List<String>) {
        val regex = Regex(literals.joinToString("(.{0,80}?)") { Regex.escape(it) }, RegexOption.DOT_MATCHES_ALL)
        val weight = literals.sumOf { it.length }
    }

    /** Os textos do app (todas as strings dos recursos, na língua atual). */
    class Vocabulary(strings: Collection<String>) {
        private val exact = HashSet<String>()
        private val templates = ArrayList<Template>()
        init {
            for (raw in strings) {
                val s = raw.trim()
                if (s.length < 2) continue
                val parts = s.split(FORMAT)
                if (parts.size == 1) { exact += s; continue }
                if (parts.size > 5 || parts.sumOf { it.trim().length } < 3) continue   // "%s" sozinho casaria com tudo
                templates += Template(parts)
            }
        }
        internal fun isOwn(t: String) = t in exact
        internal fun template(t: String): Pair<Template, MatchResult>? =
            templates.mapNotNull { tp -> tp.regex.matchEntire(t)?.let { tp to it } }.maxByOrNull { it.first.weight }
    }

    private fun maskWords(t: String): String =
        RUN.replace(WORD.replace(t) { m -> if (m.value.lowercase() in KEEP) m.value else MASK }, MASK)

    /** Como as telas juntam vários textos do app numa caixa só: título e detalhe em linhas, medidas separadas por " · ". */
    private val SEPARATORS = listOf("\n", " · ")

    /** Uma linha pronta para a IA: texto do app como está; argumentos e qualquer outra linha, com as palavras mascaradas. */
    fun line(text: String, v: Vocabulary): String {
        val whole = text.trim().replace('\n', ' ')
        if (v.isOwn(whole)) return whole
        val t = ADDRESS.replace(text.trim(), MASK)
        val flat = t.replace('\n', ' ')
        val hit = v.template(t)
        // Caixa montada com vários textos (#2382): cada pedaço é reconhecido sozinho, senão "-57 dBm" e "297 medições em
        // 24 h" viravam números soltos e a IA acusava a tela certa. Um texto do app que já tem o separador vale inteiro.
        val sep = SEPARATORS.firstOrNull { it in t && hit?.first?.literals?.any { l -> it in l } != true }
        if (sep != null) return t.split(sep).joinToString(sep.replace('\n', ' ')) { line(it, v) }
        val (tp, m) = hit ?: return maskWords(flat)
        return buildString {
            tp.literals.forEachIndexed { i, lit -> append(lit); if (i < tp.literals.size - 1) append(maskWords(m.groupValues[i + 1])) }
        }
    }

    fun mask(texts: List<String>, v: Vocabulary): List<String> = texts.map { line(it, v) }
}
