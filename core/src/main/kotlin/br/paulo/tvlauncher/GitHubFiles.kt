package br.paulo.tvlauncher

import java.io.File
import java.io.IOException

/**
 * Baixa da API e das Releases do GitHub (texto ou arquivo), com o nosso User-Agent e o Accept do GitHub. Enxugamento da
 * G (01/12/2026): o Atualizador e a LojaCurada tinham cada um a sua cópia destas mesmas funções.
 */
object GitHubFiles {
    private fun request(url: String, readMs: Int) = Http.Request(url, connectMs = 15_000, readMs = readMs,
        headers = mapOf("Accept" to "application/vnd.github+json"))

    /** O corpo como texto; qualquer resposta que não seja 200 vira IOException. */
    fun text(url: String, readMs: Int = 30_000): String = Http.call(request(url, readMs)) { r ->
        if (r.code != 200) throw IOException("HTTP ${r.code} em $url")
        r.stream()!!.bufferedReader().use { it.readText() }
    }

    /** Grava o corpo em [dest]. Passou de [maxBytes]: IOException (o arquivo pela metade fica para quem chamou apagar). */
    fun download(url: String, dest: File, readMs: Int = 30_000, maxBytes: Long = Long.MAX_VALUE) {
        Http.call(request(url, readMs)) { r ->
            if (r.code != 200) throw IOException("HTTP ${r.code} em $url")
            r.stream()!!.use { e ->
                dest.outputStream().use { s ->
                    val b = ByteArray(64 * 1024); var total = 0L
                    while (true) {
                        val n = e.read(b); if (n < 0) break
                        total += n; if (total > maxBytes) throw IOException("maior que o limite")
                        s.write(b, 0, n)
                    }
                }
            }
        }
    }
}
