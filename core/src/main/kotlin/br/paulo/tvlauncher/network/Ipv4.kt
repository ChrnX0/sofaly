package br.paulo.tvlauncher.network

/**
 * Um IPv4 digitado ou recebido, lido de um jeito só (30/11/2026, varredura de órfãos da Revisão: Jogos, Presenca, CasaHA,
 * HomeAssistantFinder e JuntoRegras liam cada um do seu jeito, e "010.0.0.1" valia numa tela e não em outra).
 * Estrito: 4 partes, só dígitos, 0..255, sem zero à esquerda ("010" lê como octal em alguns sistemas) e sem sinal.
 */
object Ipv4 {
    fun parse(text: String): IntArray? {
        val p = text.split('.')
        if (p.size != 4) return null
        return IntArray(4) { i ->
            val x = p[i]
            if (x.isEmpty() || x.length > 3 || !x.all { it in '0'..'9' } || (x.length > 1 && x[0] == '0')) return null
            x.toInt().takeIf { it <= 255 } ?: return null
        }
    }

    fun valid(text: String): Boolean = parse(text) != null

    /**
     * A forma única ("192.168.1.5") de um IPv4, aceitando também zero à esquerda, lido sempre como decimal
     * ("192.168.001.005"). Revisão, 01/12/2026: depois do [parse] estrito, um IP guardado antes com zeros (PC do card
     * Jogos, endereço do Home Assistant) passou a ser recusado. Use ao ler e ao gravar; null = não é IPv4.
     */
    fun canonical(text: String): String? {
        val p = text.trim().split('.')
        if (p.size != 4) return null
        return p.map { x ->
            if (x.isEmpty() || x.length > 3 || !x.all { it in '0'..'9' }) return null
            x.toInt().takeIf { it <= 255 } ?: return null
        }.joinToString(".")
    }

    /** Faixas de casa (RFC 1918): 10/8, 172.16/12, 192.168/16. */
    fun isPrivate(n: IntArray): Boolean = n[0] == 10 || (n[0] == 172 && n[1] in 16..31) || (n[0] == 192 && n[1] == 168)
}
