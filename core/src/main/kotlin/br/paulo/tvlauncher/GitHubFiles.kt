package br.paulo.tvlauncher

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Baixa da API e das Releases do GitHub (texto ou arquivo), com o nosso User-Agent e o Accept do GitHub. Enxugamento da
 * G (01/12/2026): o Atualizador e a LojaCurada tinham cada um a sua cópia destas mesmas funções.
 */
object GitHubFiles {
    private fun open(url: String, readMs: Int) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000
        readTimeout = readMs
        setRequestProperty("User-Agent", Http.USER_AGENT)
        setRequestProperty("Accept", "application/vnd.github+json")
    }

    /** O corpo como texto; qualquer resposta que não seja 200 vira IOException. */
    fun text(url: String, readMs: Int = 30_000): String {
        val c = open(url, readMs)
        try {
            if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode} em $url")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally { c.disconnect() }
    }

    /** Grava o corpo em [dest]. Passou de [maxBytes]: IOException (o arquivo pela metade fica para quem chamou apagar). */
    fun download(url: String, dest: File, readMs: Int = 30_000, maxBytes: Long = Long.MAX_VALUE) {
        val c = open(url, readMs)
        try {
            if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode} em $url")
            c.inputStream.use { e ->
                dest.outputStream().use { s ->
                    val b = ByteArray(64 * 1024); var total = 0L
                    while (true) {
                        val n = e.read(b); if (n < 0) break
                        total += n; if (total > maxBytes) throw IOException("maior que o limite")
                        s.write(b, 0, n)
                    }
                }
            }
        } finally { c.disconnect() }
    }
}
