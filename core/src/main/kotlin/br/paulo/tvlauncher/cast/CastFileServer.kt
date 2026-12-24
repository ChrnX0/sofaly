package br.paulo.tvlauncher.cast

import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket

/**
 * Os sockets do "servidor de um arquivo só" ([CastShare] decide, este aqui só fala TCP).
 * Porquê: o Chromecast baixa a mídia sozinho; foto ou vídeo que mora nesta TV (pendrive, pasta da rede) precisa de um endereço.
 * Para quê: "Transmitir" funcionar para arquivo local sem expor mais nada: cada transmissão = uma ficha para um arquivo,
 * só para quem está na rede da casa ([allow]), e a porta fecha quando não há mais ficha.
 * Como: porta efêmera em todas as interfaces; uma thread aceita, uma thread curta por pedido (o Chromecast faz vários, com faixa de bytes).
 * [open] devolve o fluxo a partir de um byte (arquivo local: seek; rede: skip). Nada é lido além do pedido.
 * Liga com: [CastShare] (fichas e respostas), CastFlow no :ui (monta o Job com o endereço), HomeLan (o [allow] real).
 */
class CastFileServer(
    private val allow: (Socket) -> Boolean,
    private val share: CastShare = CastShare(),
    private val hostFor: () -> String?,
    /** Busca o endereço real do repasse ([CastRelay]); null = sem repasse (o :ui liga ao Http.call). O bloco roda com a resposta aberta. */
    private val fetch: ((url: String, headers: Map<String, String>, parent: String?, use: (CastRelay.Upstream) -> Unit) -> Unit)? = null,
    private val relay: CastRelay = CastRelay(),
) {
    /** Como abrir cada arquivo cadastrado, a partir de [CastShare.Entry.path] (um id opaco, nunca um caminho vindo do pedido). */
    private val openers = HashMap<String, (Long) -> InputStream>()
    private var server: ServerSocket? = null
    /** Conexões em andamento: ao parar a transmissão elas fecham junto (um fluxo repassado não pode seguir gastando Wi-Fi sem dono). */
    private val ativas = HashSet<Socket>()

    /** Endereço http completo para o Chromecast buscar, ou null sem rede. Abre a porta se preciso. */
    @Synchronized fun publish(displayName: String, contentType: String, length: Long, open: (Long) -> InputStream): String? {
        val host = hostFor() ?: return null
        val s = server ?: ServerSocket(0, 8, InetAddress.getByName("0.0.0.0")).also { server = it; accept(it) }
        val id = "f" + openers.size + "-" + System.nanoTime()
        openers[id] = open
        val path = share.add(id, length, contentType, displayName)
        return "http://$host:${s.localPort}$path"
    }

    /** Endereço http curto, sem credencial, que a TV repassa para [url] (ver [CastRelay]). Null sem rede, sem repasse ou alvo recusado. */
    @Synchronized fun publishRelay(url: String, userAgent: String? = null): String? {
        if (fetch == null || !CastRelay.allowedTarget(url)) return null
        val host = hostFor() ?: return null
        val s = server ?: ServerSocket(0, 8, InetAddress.getByName("0.0.0.0")).also { server = it; accept(it) }
        return "http://$host:${s.localPort}${relay.add(url, userAgent)}"
    }

    /** A porta está aberta (para teste: conectar na porta de volta é instável, outro processo pode reaproveitá-la). */
    @Synchronized fun listening(): Boolean = server?.isClosed == false

    /** Fecha a porta e esquece todas as fichas. */
    @Synchronized fun stop() {
        share.revokeAll(); relay.revokeAll(); openers.clear()
        runCatching { server?.close() }; server = null
        synchronized(ativas) { ativas.toList().also { ativas.clear() } }.forEach { runCatching { it.close() } }
    }

    @Synchronized private fun opener(id: String) = openers[id]

    private fun accept(s: ServerSocket) {
        Thread({
            while (!s.isClosed) {
                val c = try { s.accept() } catch (e: Exception) { break }
                Thread({ serve(c) }, "cast-file").apply { isDaemon = true; start() }
            }
        }, "cast-file-accept").apply { isDaemon = true; start() }
    }

    internal fun serve(c: Socket) {
        synchronized(ativas) { ativas += c }
        c.use {
            try {
                if (!listening()) return   // parou entre o aceite e o cadastro: não serve
                if (!allow(c)) return
                c.soTimeout = 15_000
                val head = readHead(c.getInputStream()) ?: return
                val out = c.getOutputStream()
                if (head.startsWith("GET " + CastRelay.PREFIX) || head.startsWith("HEAD " + CastRelay.PREFIX) || head.startsWith("OPTIONS " + CastRelay.PREFIX)) { serveRelay(head, out); return }
                val r = share.answer(head)
                val sb = StringBuilder("HTTP/1.1 ${r.status} ${CastShare.statusText(r.status)}\r\n")
                r.headers.forEach { (k, v) -> sb.append(k).append(": ").append(v).append("\r\n") }
                sb.append(CORS)
                sb.append("Connection: close\r\n\r\n")
                out.write(sb.toString().toByteArray(Charsets.ISO_8859_1))
                val e = r.body ?: run { out.flush(); return }
                val open = opener(e.path) ?: return
                open(r.start).use { inp ->
                    var left = r.length
                    val buf = ByteArray(64 * 1024)
                    val alive = Every(share.renewEveryMs) { share.renew(e) }
                    while (left > 0) {
                        val n = inp.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                        if (n < 0) break
                        out.write(buf, 0, n); left -= n
                        alive.tick()
                    }
                }
                out.flush()
            } catch (_: Exception) { /* o Chromecast fecha no meio ao pular; é normal */ }
            finally { synchronized(ativas) { ativas -= c } }
        }
    }

    /** `GET /relay/<ficha>/<nome>`: busca o endereço real da ficha e repassa. Lista HLS volta reescrita; o resto passa como veio. */
    private fun serveRelay(head: String, out: java.io.OutputStream) {
        fun plain(status: Int, vararg h: Pair<String, String>) {
            val sb = StringBuilder("HTTP/1.1 $status ${CastShare.statusText(status)}\r\n")
            (mapOf("Content-Length" to "0") + h).forEach { (k, v) -> sb.append(k).append(": ").append(v).append("\r\n") }
            out.write(sb.append(CORS).append("Connection: close\r\n\r\n").toString().toByteArray(Charsets.ISO_8859_1)); out.flush()
        }
        val lines = head.split("\r\n", "\n")
        val parts = lines.first().split(' ')
        val get = parts[0] == "GET"
        // Pré-voo do navegador do receptor (ele busca a lista HLS por XHR e o Range força a consulta): sem isto ele bloqueia tudo.
        if (parts[0] == "OPTIONS") return plain(204, "Access-Control-Allow-Methods" to "GET, HEAD, OPTIONS", "Access-Control-Allow-Headers" to "Range, Content-Type, Accept, Origin", "Access-Control-Max-Age" to "600")
        val seg = parts.getOrNull(1)?.substringBefore('?')?.split('/') ?: return plain(400)
        if (seg.size != 4 || seg[1] != "relay") return plain(404)
        val target = relay.find(seg[2]) ?: return plain(404)
        val f = fetch ?: return plain(404)
        val range = lines.drop(1).firstOrNull { it.startsWith("range:", ignoreCase = true) }?.substringAfter(':')?.trim()
        val headers = buildMap {
            target.userAgent?.let { put("User-Agent", it) }
            if (range != null) put("Range", range)
        }
        var answered = false
        try {
            f(target.url, headers, target.parent) { up ->
                val ok = up.code in 200..299
                if (!ok) { plain(502); answered = true; return@f }
                val ct = up.header("Content-Type")
                if (CastRelay.isPlaylist(ct, up.url)) {
                    val text = up.stream()?.use { CastRelay.readPlaylist(it) }
                    if (text == null) { plain(502); answered = true; return@f }
                    val me = "http://" + (hostFor() ?: "0.0.0.0") + ":" + (server?.localPort ?: 0)
                    relay.listSeen(up.url, CastRelay.refsIn(text))
                    val body = CastRelay.rewritePlaylist(text, up.url) { u -> me + relay.add(u, target.userAgent, up.url) }
                        .toByteArray(Charsets.UTF_8)
                    val sb = StringBuilder("HTTP/1.1 200 OK\r\nContent-Type: application/vnd.apple.mpegurl\r\nContent-Length: ${body.size}\r\nCache-Control: no-store\r\n${CORS}Connection: close\r\n\r\n")
                    out.write(sb.toString().toByteArray(Charsets.ISO_8859_1))
                    if (get) out.write(body)
                    out.flush(); answered = true; return@f
                }
                val sb = StringBuilder("HTTP/1.1 ${if (up.code == 206) 206 else 200} ${if (up.code == 206) "Partial Content" else "OK"}\r\n")
                sb.append("Content-Type: ").append(ct ?: "application/octet-stream").append("\r\n")
                up.header("Content-Length")?.takeIf { l -> l.all { it.isDigit() } && l.isNotEmpty() }?.let { sb.append("Content-Length: ").append(it).append("\r\n") }
                up.header("Content-Range")?.let { sb.append("Content-Range: ").append(it).append("\r\n") }
                up.header("Accept-Ranges")?.let { sb.append("Accept-Ranges: ").append(it).append("\r\n") }
                sb.append("Cache-Control: no-store\r\n").append(CORS).append("Connection: close\r\n\r\n")
                out.write(sb.toString().toByteArray(Charsets.ISO_8859_1)); answered = true
                if (get) up.stream()?.use { inp ->
                    val buf = ByteArray(32 * 1024)
                    val alive = Every(relay.renewEveryMs) { relay.find(seg[2]) }
                    while (true) { val n = inp.read(buf); if (n < 0) break; out.write(buf, 0, n); alive.tick() }
                }
                out.flush()
            }
        } catch (e: java.io.IOException) {
            if (!answered) runCatching { plain(502) }   // o Chromecast fechando no meio, ou a origem caindo
        }
    }

    /** Renova a ficha enquanto o aparelho lê: um filme inteiro num pedido só passa do prazo sem nenhum pedido novo. */
    private class Every(private val ms: Long, private val run: () -> Unit) {
        private fun nextTurn() = System.nanoTime() + ms * 1_000_000   // relógio que só anda para a frente
        private var next = nextTurn()
        fun tick() { if (System.nanoTime() - next >= 0) { next = nextTurn(); run() } }
    }

    private companion object {
        /** O navegador do receptor lê lista HLS e segmentos por XHR a partir de outra origem: sem CORS ele bloqueia. Só vale na LAN, com ficha/endereço secreto. */
        const val CORS = "Access-Control-Allow-Origin: *\r\nAccess-Control-Expose-Headers: Content-Length, Content-Range, Accept-Ranges\r\n"
    }

    private fun readHead(i: InputStream): String? {
        val sb = StringBuilder()
        while (sb.length < 8192) {
            val b = i.read(); if (b < 0) return null
            sb.append(b.toChar())
            if (sb.endsWith("\r\n\r\n")) return sb.toString()
        }
        return null
    }
}
