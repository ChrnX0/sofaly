package br.paulo.tvlauncher.cast

import java.security.SecureRandom

/**
 * Lógica pura do "servidor de um arquivo só" que deixa o Chromecast buscar uma foto ou vídeo que mora nesta TV
 * (pendrive, rede da casa, galeria): cadastro de fichas, leitura do pedido HTTP e resposta (inclusive faixa de bytes).
 * Porquê: o Chromecast busca o arquivo SOZINHO por um endereço; arquivo local não tem endereço. Abrir a pasta inteira
 * ou o painel da TV seria dar acesso demais, então cada transmissão cria UMA ficha para UM arquivo.
 * Para quê: "Transmitir" funcionar também para o que não está na internet, sem expor mais nada da TV.
 * Como: [add] devolve o caminho `/cast/<ficha>/<nome>`; só esse caminho responde; a ficha tem 128 bits aleatórios, vence
 * [ttlMs] depois do último uso e some em [revokeAll]; só GET e HEAD. O arquivo nunca é escolhido pelo pedido (sem `..`, sem pasta).
 * Liga com: [CastPlan] (vê a extensão no nome), CastFileServer no :ui (os sockets), [CastCompat] (o endereço é da rede, não loopback).
 */
class CastShare(
    private val ttlMs: Long = 2 * 60 * 60_000L,
    private val clock: () -> Long = System::currentTimeMillis,
    private val random: SecureRandom = SecureRandom(),
    private val maxEntries: Int = 8,
) {
    data class Entry(val path: String, val length: Long, val contentType: String, val displayName: String, val expiresAt: Long)

    private val entries = LinkedHashMap<String, Entry>()

    /** Cadastra [path] (arquivo existente de [length] bytes) e devolve o caminho público `/cast/<ficha>/<nome>`. */
    @Synchronized fun add(path: String, length: Long, contentType: String, displayName: String): String {
        purge()
        while (entries.size >= maxEntries) entries.remove(entries.keys.first())
        val token = ByteArray(16).also(random::nextBytes).joinToString("") { "%02x".format(it) }
        entries[token] = Entry(path, length, contentType, displayName, clock() + ttlMs)
        return "/cast/$token/${safeName(displayName)}"
    }

    @Synchronized fun revokeAll() { entries.clear() }
    @Synchronized fun count(): Int { purge(); return entries.size }

    @Synchronized private fun purge() { val now = clock(); entries.values.removeAll { it.expiresAt <= now } }
    /** Renova o prazo de quem é pedido: com o prazo contado do cadastro, um filme acima de 2 h virava 404 no meio (24/12/2026). */
    @Synchronized private fun find(token: String): Entry? {
        purge()
        val e = entries[token] ?: return null
        return e.copy(expiresAt = clock() + ttlMs).also { entries[token] = it }
    }

    /** De quanto em quanto tempo quem está mandando um arquivo longo deve chamar [renew] para a ficha não vencer no meio. */
    val renewEveryMs: Long get() = ttlMs / 8

    /** O arquivo de [e] ainda está sendo lido pelo aparelho: a ficha continua valendo. */
    @Synchronized fun renew(e: Entry) {
        entries.entries.firstOrNull { it.value.path == e.path }?.let { it.setValue(it.value.copy(expiresAt = clock() + ttlMs)) }
    }

    /** O que o servidor deve fazer: [status] e cabeçalhos; se [body] não for null, mandar [length] bytes do arquivo a partir de [start]. */
    data class Reply(
        val status: Int, val headers: Map<String, String>,
        val body: Entry? = null, val start: Long = 0, val length: Long = 0,
    )

    /** [head] = o texto do pedido até a linha em branco. Nunca lança. */
    fun answer(head: String): Reply {
        val lines = head.split("\r\n", "\n")
        val parts = lines.firstOrNull()?.split(' ') ?: return error(400)
        if (parts.size < 3) return error(400)
        val method = parts[0]
        if (method != "GET" && method != "HEAD") return error(405, "Allow" to "GET, HEAD")
        val seg = parts[1].substringBefore('?').split('/')
        // "" / "cast" / ficha / nome (o nome só enfeita: quem manda é a ficha)
        if (seg.size != 4 || seg[0] != "" || seg[1] != "cast") return error(404)
        val e = find(seg[2]) ?: return error(404)
        val range = lines.drop(1).firstOrNull { it.startsWith("range:", ignoreCase = true) }?.substringAfter(':')?.trim()
        val base = mapOf("Content-Type" to e.contentType, "Accept-Ranges" to "bytes", "Cache-Control" to "no-store")
        val get = method == "GET"
        if (e.length == 0L) return Reply(200, base + ("Content-Length" to "0"))
        if (range == null) return Reply(200, base + ("Content-Length" to e.length.toString()), if (get) e else null, 0, e.length)
        val r = parseRange(range, e.length) ?: return Reply(416, mapOf("Content-Range" to "bytes */${e.length}", "Content-Length" to "0"))
        val len = r.last - r.first + 1
        return Reply(206, base + mapOf("Content-Length" to len.toString(), "Content-Range" to "bytes ${r.first}-${r.last}/${e.length}"),
            if (get) e else null, r.first, len)
    }

    private fun error(status: Int, vararg extra: Pair<String, String>) = Reply(status, mapOf("Content-Length" to "0") + extra)

    companion object {
        /** `bytes=a-b`, `bytes=a-` ou `bytes=-n`. Uma faixa só; mais de uma ou fora do arquivo = null (416). */
        fun parseRange(h: String, length: Long): LongRange? {
            val spec = h.trim().removePrefix("bytes=").takeIf { h.trim().startsWith("bytes=") && !it.contains(',') } ?: return null
            val (a, b) = spec.split('-', limit = 2).let { if (it.size == 2) it[0].trim() to it[1].trim() else return null }
            return if (a.isEmpty()) {
                val n = b.toLongOrNull()?.takeIf { it > 0 } ?: return null
                (maxOf(0, length - n)) until length
            } else {
                val s = a.toLongOrNull()?.takeIf { it in 0 until length } ?: return null
                val e = if (b.isEmpty()) length - 1 else (b.toLongOrNull() ?: return null).coerceAtMost(length - 1)
                if (e < s) null else s..e
            }
        }

        /** Só letras, números, ponto, hífen e sublinhado: o nome vai no endereço e a extensão diz o tipo ao [CastPlan]. */
        fun safeName(n: String): String = n.map { if (it.isLetterOrDigit() && it.code < 128 || it in "._-") it else '_' }.joinToString("").trim('.').ifEmpty { "arquivo" }

        fun statusText(s: Int) = when (s) { 200 -> "OK"; 206 -> "Partial Content"; 400 -> "Bad Request"; 404 -> "Not Found"; 405 -> "Method Not Allowed"; 416 -> "Range Not Satisfiable"; else -> "Error" }
    }
}
