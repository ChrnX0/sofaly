package br.paulo.tvlauncher.network

import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.txt
import java.net.HttpURLConnection
import java.net.URL

/**
 * Teste de velocidade da internet (download): baixa 25 MB do servidor de teste da Cloudflare e mede o tempo.
 * É a velocidade real até a internet (diferente da do Wi-Fi, que é só TV <-> roteador). Chamar fora da thread da tela.
 * Devolve números (30/11/2026): o texto da tela sai de [texto], e o resto do sistema (painel, MCP, teto de qualidade)
 * pode usar a medida sem desmontar uma frase traduzida.
 */
object Velocidade {
    /** [mbps] = megabits por segundo; [megabytes] baixados; em [segundos]. */
    data class Medida(val mbps: Double, val megabytes: Double, val segundos: Double)

    /** Mede (até 15 s); null se a rede falhou. */
    fun medir(): Medida? = try {
        val bytesPedidos = 25_000_000
        val conexao = URL("https://speed.cloudflare.com/__down?bytes=$bytesPedidos").openConnection() as HttpURLConnection
        conexao.connectTimeout = 8000
        conexao.readTimeout = 20000
        val inicio = System.nanoTime()
        var total = 0L
        // try/finally (item 31 da revisão): antes um erro no meio do download pulava o disconnect().
        try {
            conexao.inputStream.use { entrada ->
                val buffer = ByteArray(64 * 1024)
                // Limite de 15 s no total (auditoria 10/11): numa rede lenta os 25 MB levavam minutos e seguravam a tela de
                // Configurações; a velocidade sai do que chegou até ali.
                while (System.nanoTime() - inicio < 15_000_000_000L) {
                    val n = entrada.read(buffer)
                    if (n < 0) break
                    total += n
                }
            }
        } finally { conexao.disconnect() }
        val segundos = (System.nanoTime() - inicio) / 1e9
        Medida(mbps = total * 8 / segundos / 1e6, megabytes = total / 1e6, segundos = segundos)
    } catch (e: Exception) {
        null
    }

    /** A frase da tela de Configurações ("x Mbps (y MB em z s)") ou a de falha. */
    fun texto(m: Medida?): String =
        if (m == null) txt(R.string.vel_falhou) else txt(R.string.vel_resultado, m.mbps, m.megabytes, m.segundos)
}
