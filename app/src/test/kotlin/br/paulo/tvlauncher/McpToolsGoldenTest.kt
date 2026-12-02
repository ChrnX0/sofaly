package br.paulo.tvlauncher

import br.paulo.tvlauncher.mcp.McpFerramentas
import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * A lista de ferramentas do MCP (nomes, descrições, esquemas e anotações) não muda sem querer, por exemplo quando o
 * código troca de módulo (refatoração G, fase B, 02/12/2026). O arquivo de ouro tem uma linha por ferramenta, em ordem
 * de nome: o nome, onde ela existe ("sala" = só na versão do site; "sala+play" = também na da Play) e os 16 primeiros
 * dígitos hex do SHA-256 do JSON canônico dela. Mudou de propósito (texto novo, ferramenta nova)? A falha mostra o
 * texto novo: ele vai para app/src/test/resources/mcp-tools-golden.txt.
 */
class McpToolsGoldenTest {
    /** JSON com as chaves em ordem: a ordem interna do JSONObject (HashMap) nunca muda o resultado. */
    private fun canon(v: Any?): String = when (v) {
        is JSONObject -> v.keys().asSequence().sorted().joinToString(",", "{", "}") { JSONObject.quote(it) + ":" + canon(v.get(it)) }
        is JSONArray -> (0 until v.length()).joinToString(",", "[", "]") { canon(v.get(it)) }
        is String -> JSONObject.quote(v)
        null, JSONObject.NULL -> "null"
        else -> v.toString()
    }

    private fun hash(t: JSONObject): String =
        MessageDigest.getInstance("SHA-256").digest(canon(t).toByteArray()).take(8).joinToString("") { "%02x".format(it) }

    private fun texto(): String {
        val linhas = McpFerramentas.allTools().map { t ->
            val nome = t.getString("name")
            "$nome ${if (PlayPolicy.mcpToolAllowed(nome, play = true)) "sala+play" else "sala"} ${hash(t)}"
        }.sorted()
        return (listOf("# ferramenta onde sha256(json canônico)[0..16]") + linhas).joinToString("\n", postfix = "\n")
    }

    @Test fun toolListMatchesGolden() {
        val ouro = javaClass.getResource("/mcp-tools-golden.txt")?.readText()?.replace("\r\n", "\n")
        val agora = texto()
        assertEquals("A lista de ferramentas do MCP mudou. Se foi de propósito, app/src/test/resources/mcp-tools-golden.txt passa a ser:\n$agora",
            ouro, agora)
    }

    @Test fun toolNamesAreUnique() {
        val nomes = McpFerramentas.allTools().map { it.getString("name") }
        assertEquals("nomes repetidos: ${nomes.groupBy { it }.filter { it.value.size > 1 }.keys}", nomes.size, nomes.toSet().size)
    }

    @Test fun onlyPlayRemovedToolsAreSiteOnly() {
        // Na versão da Play some exatamente o que a PlayPolicy tira: nem uma ferramenta a mais, nem um nome que não existe.
        val soSala = McpFerramentas.allTools().map { it.getString("name") }.filterNot { PlayPolicy.mcpToolAllowed(it, play = true) }.toSet()
        assertEquals(PlayPolicy.PLAY_REMOVED_MCP_TOOLS, soSala)
    }
}
