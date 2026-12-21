package br.paulo.tvlauncher.network

/**
 * Uma pergunta de DNS sobre TLS (DoT, RFC 7858) montada e lida à mão, para saber se um servidor fixo VOLTOU a
 * responder sem trocar o DNS da casa para testar (14/12/2026).
 *
 * Por quê: quando o servidor escolhido cai, [Dns.voltarAoAutomaticoSeQuebrado] põe a TV no Automático. Antes nada
 * tentava o escolhido de novo, e uma queda de minutos virava dias sem o filtro escolhido (a Sala ficou sem o filtro de
 * malware da Cloudflare desde pelo menos 09/12, com a porta 853 dela aberta e respondendo).
 *
 * Aqui só a parte pura (montar a pergunta e conferir a resposta), testada no PC em DotProbeTest. A conexão (TLS com
 * o certificado e o nome conferidos) fica em [Dns.servidorResponde].
 */
object DotProbe {
    /**
     * Pergunta "endereço IPv4 (A) de [nome]?" já com os 2 bytes de tamanho na frente, como o DoT pede (mesmo formato
     * do DNS por TCP). [id] volta igual na resposta: é como se sabe que a resposta é desta pergunta.
     */
    fun pergunta(id: Int, nome: String): ByteArray {
        val corpo = java.io.ByteArrayOutputStream()
        fun u16(v: Int) { corpo.write((v shr 8) and 0xFF); corpo.write(v and 0xFF) }
        u16(id and 0xFFFF)
        u16(0x0100)            // flags: pergunta comum, "pode buscar por mim" (RD)
        u16(1); u16(0); u16(0); u16(0)   // 1 pergunta, nenhuma resposta/autoridade/extra
        for (parte in nome.trimEnd('.').split('.')) {
            val b = parte.toByteArray(Charsets.US_ASCII)
            require(b.size in 1..63) { "nome inválido" }
            corpo.write(b.size); corpo.write(b)
        }
        corpo.write(0)         // fim do nome
        u16(1); u16(1)         // tipo A, classe IN
        val c = corpo.toByteArray()
        return byteArrayOf(((c.size shr 8) and 0xFF).toByte(), (c.size and 0xFF).toByte()) + c
    }

    /**
     * A [resposta] (sem os 2 bytes de tamanho) diz que o servidor resolveu de verdade? Mesmo [id], é resposta (QR),
     * código 0 (NOERROR) e pelo menos 1 registro na resposta. Qualquer outra coisa (SERVFAIL, recusado, truncado,
     * vazio) = não serve.
     */
    fun respostaBoa(id: Int, resposta: ByteArray): Boolean {
        if (resposta.size < 12) return false
        fun u16(i: Int) = ((resposta[i].toInt() and 0xFF) shl 8) or (resposta[i + 1].toInt() and 0xFF)
        if (u16(0) != (id and 0xFFFF)) return false
        val flags = u16(2)
        if (flags and 0x8000 == 0) return false   // não é resposta
        if (flags and 0x000F != 0) return false   // rcode diferente de NOERROR
        return u16(6) > 0                         // ANCOUNT
    }
}
