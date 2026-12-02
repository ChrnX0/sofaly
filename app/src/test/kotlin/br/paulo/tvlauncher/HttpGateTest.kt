package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Cliente HTTP único (refatoração G, 02/12/2026): todo pedido passa por [Http.call], com tempos, teto de bytes, agente e
 * redirecionamento conferido ditos no [Http.Request]. Este teste recusa conexão própria (`openConnection()`) fora das
 * exceções abaixo, cada uma com o motivo; arquivo que sai da lista sai também daqui.
 */
class HttpGateTest {
    /** Quem ainda abre a própria conexão, e por quê. */
    private val excecoes = mapOf(
        "Http.kt" to "a própria porta",
        "AtrasoRadio.kt" to "rádio sem fim: a conexão é cortada de outra thread ao parar",
        "GravacaoCanal.kt" to "gravação: o fluxo do canal e cada pedaço do HLS são lidos depois que a função volta",
        "PlayerCarga.kt" to "o fluxo da lista é entregue aberto para quem lê aos poucos",
        "Nuvem.kt" to "abrirLink devolve o fluxo do arquivo aberto para a cópia",
        "UnifiCliente.kt" to "TLS próprio do roteador (SSLSocketFactory/HostnameVerifier da conexão)",
        "PublicCertificate.kt" to "transporte do ACME: lê todos os cabeçalhos da resposta (Replay-Nonce, Location, Link) e o corpo de qualquer código",
    )

    private val proibido = Regex("""\.openConnection\(\s*\)""")

    private fun achados() = CodeSource.all().flatMap { f ->
        f.readLines().mapIndexedNotNull { i, l ->
            val t = l.trimStart()
            if (t.startsWith("//") || t.startsWith("*")) null
            else if (proibido.containsMatchIn(l)) f.name to "${f.name}:${i + 1}: ${t}" else null
        }
    }.toList()

    @Test fun pedidoHttpSoPeloHttpCall() {
        val fora = achados().filter { it.first !in excecoes }.map { it.second }
        assertTrue("Use Http.call (cliente HTTP único) em vez de abrir a conexão:\n" + fora.joinToString("\n"), fora.isEmpty())
    }

    @Test fun excecaoSemUsoSaiDaLista() {
        val usados = achados().map { it.first }.toSet()
        assertEquals("exceção que não abre mais conexão: tire da lista", emptySet<String>(), excecoes.keys - usados)
    }
}
