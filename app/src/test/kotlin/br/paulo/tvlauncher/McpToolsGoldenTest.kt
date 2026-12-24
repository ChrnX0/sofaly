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
    /**
     * JSON com as chaves em ordem: a ordem interna do JSONObject (HashMap) nunca muda o resultado. As aspas são feitas
     * aqui ([aspas]), não pelo JSONObject.quote: o org.json do Android escapa "/" e o da Maven não, e o ouro não pode
     * depender de qual dos dois roda o teste.
     */
    private fun canon(v: Any?): String = when (v) {
        is JSONObject -> v.keys().asSequence().sorted().joinToString(",", "{", "}") { aspas(it) + ":" + canon(v.opt(it)) }
        is JSONArray -> (0 until v.length()).joinToString(",", "[", "]") { canon(v.opt(it)) }
        is String -> aspas(v)
        null, JSONObject.NULL -> "null"
        else -> v.toString()
    }

    /** As mesmas regras do JSONObject.quote do org.json da Maven (com que o ouro foi gravado em 02/12/2026). */
    private fun aspas(s: String): String {
        val sb = StringBuilder("\"")
        var anterior = 0.toChar()
        for (c in s) {
            when {
                c == '\\' || c == '"' -> sb.append('\\').append(c)
                c == '/' -> { if (anterior == '<') sb.append('\\'); sb.append(c) }
                c == '\b' -> sb.append("\\b")
                c == '\t' -> sb.append("\\t")
                c == '\n' -> sb.append("\\n")
                c == '\u000c' -> sb.append("\\f")
                c == '\r' -> sb.append("\\r")
                c < ' ' || c in '\u0080'..'\u009f' || c in '\u2000'..'\u20ff' -> sb.append("\\u%04x".format(c.code))
                else -> sb.append(c)
            }
            anterior = c
        }
        return sb.append('"').toString()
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

    /** O aviso do shell fala do pacote instalado de verdade; com o nome antigo a IA achava que podia limpar o atual (24/12/2026). */
    @Test fun shellWarningNamesTheInstalledPackage() {
        val d = McpFerramentas.allTools().first { it.getString("name") == "executar_shell" }.getString("description")
        org.junit.Assert.assertTrue(d, "desinstalar ou limpar" in d && AppIdentity.NEW_PACKAGE in d)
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
