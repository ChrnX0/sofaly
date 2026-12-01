package br.paulo.tvlauncher

/**
 * Escape de texto para HTML e XML (os 5 caracteres especiais; o apóstrofo como &#39;, que vale nos dois). Enxugamento
 * da G (01/12/2026): eram 4 cópias (página do certificado, WebDAV, UPnP, página do MCP), cada uma escapando um pouco.
 */
object Markup {
    fun escape(t: String): String = buildString(t.length + 16) {
        for (ch in t) when (ch) {
            '&' -> append("&amp;"); '<' -> append("&lt;"); '>' -> append("&gt;")
            '"' -> append("&quot;"); '\'' -> append("&#39;"); else -> append(ch)
        }
    }
}
