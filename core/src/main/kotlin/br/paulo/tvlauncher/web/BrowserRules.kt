package br.paulo.tvlauncher.web

import java.net.URLEncoder

/**
 * Regras puras do navegador do Sofaly (item 7 da lista do cleanyourtv, 01/12/2026).
 *
 * Porquê: com o controle remoto ninguém digita endereço completo nem escapa de uma página que tenta abrir outro app.
 * Para quê: o que a pessoa digita vira página ou busca, e a página só navega por http/https. Como: [toUrl] decide
 * entre endereço e busca; [allowed] barra esquemas perigosos (intent:, file:, javascript:, content:, data:) que um
 * site usaria para abrir outro app ou ler arquivo da TV; [cursorStep] faz o cursor acelerar quanto mais o botão fica
 * apertado. Só lógica (sem Android), testada em BrowserRulesTest.
 */
object BrowserRules {
    const val SEARCH = "https://duckduckgo.com/?q="
    const val HOME = "https://duckduckgo.com/"

    /** Só http e https navegam; qualquer outro esquema (abrir app, arquivo, script) é recusado. */
    fun allowed(url: String): Boolean {
        val u = url.trim()
        return u.startsWith("http://", true) || u.startsWith("https://", true)
    }

    /**
     * O que a pessoa digitou vira um endereço: já com esquema http(s), fica; sem espaço e com ponto ("g1.globo.com",
     * "exemplo.com/a b" não) ganha https://; o resto é busca. Esquema não permitido ("javascript:...") vira busca do texto
     * em vez de rodar. Vazio = null.
     */
    fun toUrl(input: String): String? {
        val t = input.trim()
        if (t.isEmpty()) return null
        if (allowed(t)) return t
        val temEsquema = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:").containsMatchIn(t) && !Regex("^[^/\\s]+:\\d+(/|$)").containsMatchIn(t)
        if (!temEsquema && !t.contains(' ') && t.substringBefore('/').contains('.') && !t.startsWith(".") && !t.substringBefore('/').endsWith(".")) {
            return "https://$t"
        }
        return SEARCH + URLEncoder.encode(t, "UTF-8")
    }

    /** O nome do site para mostrar (sem "www."), ou o próprio texto se não der para ler. */
    fun siteName(url: String): String {
        val host = url.substringAfter("://", "").substringBefore('/').substringBefore('?').substringBefore('#').substringAfter('@').substringBefore(':')
        return host.removePrefix("www.").ifEmpty { url }
    }

    /** Pixels por passo do cursor: começa devagar (precisão) e chega ao máximo se o botão ficar apertado ([repeat] = repetições da tecla). */
    fun cursorStep(repeat: Int): Int = (MIN_STEP + repeat * 3).coerceAtMost(MAX_STEP)

    /** Só a origem da página (https://site.com/), como o navegador faria entre sites: não vaza caminho nem parâmetros. */
    fun refererOf(page: String?): String? {
        val u = page?.trim().orEmpty()
        if (!allowed(u)) return null
        val i = u.indexOf("://") + 3
        val fim = u.indexOf('/', i).let { if (it < 0) u.length else it }
        val host = u.substring(i, fim).substringAfterLast('@')
        return if (host.isEmpty()) null else u.substring(0, i) + host + "/"
    }

    const val MIN_STEP = 14   // um toque só (como o adb ou um clique rápido) já anda de verdade; a Revisão mediu 4 px com 6 e não chegava a lugar nenhum
    const val MAX_STEP = 64
}
