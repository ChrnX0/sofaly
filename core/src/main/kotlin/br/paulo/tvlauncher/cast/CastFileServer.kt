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
) {
    /** Como abrir cada arquivo cadastrado, a partir de [CastShare.Entry.path] (um id opaco, nunca um caminho vindo do pedido). */
    private val openers = HashMap<String, (Long) -> InputStream>()
    private var server: ServerSocket? = null

    /** Endereço http completo para o Chromecast buscar, ou null sem rede. Abre a porta se preciso. */
    @Synchronized fun publish(displayName: String, contentType: String, length: Long, open: (Long) -> InputStream): String? {
        val host = hostFor() ?: return null
        val s = server ?: ServerSocket(0, 8, InetAddress.getByName("0.0.0.0")).also { server = it; accept(it) }
        val id = "f" + openers.size + "-" + System.nanoTime()
        openers[id] = open
        val path = share.add(id, length, contentType, displayName)
        return "http://$host:${s.localPort}$path"
    }

    /** Fecha a porta e esquece todas as fichas. */
    @Synchronized fun stop() {
        share.revokeAll(); openers.clear()
        runCatching { server?.close() }; server = null
    }

    /** A porta aberta agora (null = fechada). Só para os testes: conferir o [stop] sem conectar numa porta efêmera que outro teste pode ter pegado. */
    internal val socket: ServerSocket? @Synchronized get() = server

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
        c.use {
            try {
                if (!allow(c)) return
                c.soTimeout = 15_000
                val head = readHead(c.getInputStream()) ?: return
                val r = share.answer(head)
                val out = c.getOutputStream()
                val sb = StringBuilder("HTTP/1.1 ${r.status} ${CastShare.statusText(r.status)}\r\n")
                r.headers.forEach { (k, v) -> sb.append(k).append(": ").append(v).append("\r\n") }
                sb.append("Connection: close\r\n\r\n")
                out.write(sb.toString().toByteArray(Charsets.ISO_8859_1))
                val e = r.body ?: run { out.flush(); return }
                val open = opener(e.path) ?: return
                open(r.start).use { inp ->
                    var left = r.length
                    val buf = ByteArray(64 * 1024)
                    while (left > 0) {
                        val n = inp.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                        if (n < 0) break
                        out.write(buf, 0, n); left -= n
                    }
                }
                out.flush()
            } catch (_: Exception) { /* o Chromecast fecha no meio ao pular; é normal */ }
        }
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
