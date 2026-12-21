package br.paulo.tvlauncher.panel

import java.io.BufferedInputStream

/**
 * A origem de quem chega pelo túnel Tailscale (04/12/2026).
 *
 * Porquê: o túnel (`tunel/main.go`) repassa o painel como TCP cru ao IP de casa da TV, então todo aparelho Tailscale
 * aparecia ao painel como o IP da própria TV: um só contador de erros de PIN para todos (um aparelho errando travava
 * os outros, e um aparelho comprometido não era separável). Agora o túnel escreve, antes dos bytes do cliente, uma
 * linha do protocolo PROXY v1 (`PROXY TCP4 <ip do aparelho> <ip da TV> <porta> <porta>`), e o painel conta os erros
 * por esse IP (100.x do Tailscale = um aparelho).
 *
 * Confiança: a linha só vale quando a conexão vem do IP da PRÓPRIA TV (o túnel disca para o IP de casa da TV, então a
 * origem é a TV). Um aparelho da rede de casa não consegue ter o IP da TV, logo não consegue fingir outra origem para
 * fugir do bloqueio. Uma linha PROXY vinda de qualquer outro lugar é recusada, nunca ignorada.
 * Um pedido HTTP nunca começa com "PROXY ", então a leitura não confunde com um pedido comum.
 */
object OrigemTunel {
    /** Maior linha do PROXY v1 pela especificação (107 bytes + CRLF). */
    private const val MAX = 108
    private const val PREFIXO = "PROXY "

    /**
     * Lê a linha PROXY, se houver, do começo de [entrada] e devolve o IP de origem; null se a conexão não começa por
     * ela (nada é consumido). Lança [ErroHttp] se há a linha mas [daTv] é falso, ou se ela é malformada.
     * [entrada] precisa aceitar mark/reset (BufferedInputStream aceita).
     */
    fun ler(entrada: BufferedInputStream, daTv: Boolean): String? {
        entrada.mark(MAX + 1)
        val inicio = ByteArray(PREFIXO.length)
        var n = 0
        while (n < inicio.size) {
            val r = entrada.read(inicio, n, inicio.size - n)
            if (r < 0) break
            n += r
        }
        if (n < inicio.size || String(inicio, Charsets.ISO_8859_1) != PREFIXO) { entrada.reset(); return null }
        if (!daTv) throw ErroHttp(400, "origem não confiável")
        val sb = StringBuilder(PREFIXO)
        while (sb.length < MAX) {
            val b = entrada.read()
            if (b < 0) throw ErroHttp(400, "linha PROXY incompleta")
            if (b == '\n'.code) break
            sb.append(b.toChar())
        }
        return analisar(sb.toString().trimEnd('\r'))
    }

    /** `PROXY TCP4|TCP6 <origem> <destino> <porta> <porta>`; só o IP de origem importa. IP literal, nunca nome. */
    internal fun analisar(linha: String): String {
        val p = linha.split(' ')
        if (p.size != 6 || p[0] != "PROXY" || (p[1] != "TCP4" && p[1] != "TCP6")) throw ErroHttp(400, "linha PROXY inválida")
        val ip = p[2]
        val ok = if (p[1] == "TCP4") ip.matches(Regex("""\d{1,3}(\.\d{1,3}){3}""")) && ip.split('.').all { it.toInt() <= 255 }
        else ip.length <= 45 && ip.all { it in "0123456789abcdefABCDEF:" } && ':' in ip
        if (!ok) throw ErroHttp(400, "IP de origem inválido")
        return ip.lowercase()
    }
}
