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
        if (!temEsquema && t.none { it.isWhitespace() } && t.substringBefore('/').contains('.') && !t.startsWith(".") && !t.substringBefore('/').endsWith(".")) {
            return "https://$t"
        }
        return SEARCH + URLEncoder.encode(t, "UTF-8")
    }

    /** O nome do site para mostrar (sem "www."), ou o próprio texto se não der para ler. */
    fun siteName(url: String): String {
        val host = authorityOf(url.trim()).substringAfterLast('@').substringBefore(':')
        return host.removePrefix("www.").ifEmpty { url }
    }

    /** Pixels por passo do cursor: começa devagar (precisão) e chega ao máximo se o botão ficar apertado ([repeat] = repetições da tecla). */
    fun cursorStep(repeat: Int): Int = (MIN_STEP + repeat * 3).coerceAtMost(MAX_STEP)

    /**
     * Aviso de site sem cadeado (item 3 da fila do navegador, 02/12/2026). Porquê: na TV não há barra de endereço com
     * cadeado, e quem digita uma senha numa página http a manda aberta pela rede. Para quê: a barra do navegador mostra
     * "Não seguro" em vermelho quando a página é http. Como: só o esquema decide (https = ok); endereço que não é
     * http/https nem chega a navegar ([allowed]), então vira false aqui.
     */
    fun semCadeado(url: String?): Boolean = url?.trim()?.startsWith("http://", true) == true

    /** Só a origem da página (https://site.com/), como o navegador faria entre sites: não vaza caminho nem parâmetros. */
    fun refererOf(page: String?): String? {
        val u = page?.trim().orEmpty()
        if (!allowed(u)) return null
        val i = u.indexOf("://") + 3
        val host = authorityOf(u).substringAfterLast('@')
        return if (host.isEmpty()) null else u.substring(0, i) + host + "/"
    }

    /**
     * Versão para TV do site, quando existe (item 1 da fila do navegador, 02/12/2026). Porquê: a página comum de
     * youtube.com é feita para mouse e tela pequena; a versão /tv é feita para controle remoto e letra grande.
     * Para quê: quem digita ou toca num link do YouTube cai direto na versão de sofá. Como: tabela fechada de sites
     * (só entra aqui quem tem versão de TV de verdade); devolve null se o site não tem ou se o endereço já é o da TV
     * (sem laço). Só o endereço da página principal é trocado; "watch?v=" vira /tv#/watch?v= para abrir o vídeo certo.
     */
    fun tvVersion(url: String): String? {
        val u = url.trim()
        if (!allowed(u)) return null
        val host = siteHost(u)
        if (host !in TV_HOSTS_YOUTUBE) return null
        val resto = u.substringAfter("://").substringAfter('/', "")   // caminho + parâmetros
        if (Regex("^tv([/?#]|$)").containsMatchIn(resto)) return null                       // já é a versão da TV
        val v = Regex("[?&]v=([\\w-]{6,})").find(resto)?.groupValues?.get(1)
        return if (resto.startsWith("watch") && v != null) "https://www.youtube.com/tv#/watch?v=$v" else "https://www.youtube.com/tv"
    }

    /** O "user agent" de TV que a versão de TV exige; null = usa o padrão do WebView (todos os outros sites). */
    fun userAgentFor(url: String): String? = if (siteHost(url.trim()) in TV_HOSTS_YOUTUBE && Regex("^[a-z]+://[^/]+/tv([/?#]|$)", RegexOption.IGNORE_CASE).containsMatchIn(url.trim())) TV_USER_AGENT else null

    /** Tamanho da letra em %: a versão de TV já é feita para ver de longe (100); as demais páginas ganham letra maior. */
    fun textZoomFor(url: String): Int = if (userAgentFor(url) != null) 100 else TEXT_ZOOM

    /** O trecho "usuario@host:porta", cortado como o Chromium corta (também em "\\"). Um só para o navegador inteiro. */
    internal fun authorityOf(u: String): String {
        val depois = u.substringAfter("://", "")
        val fim = depois.indexOfFirst { it == '/' || it == '\\' || it == '?' || it == '#' }
        return if (fim < 0) depois else depois.substring(0, fim)
    }

    internal fun siteHost(u: String): String =
        authorityOf(u).substringAfterLast('@').substringBefore(':').lowercase()

    private val TV_HOSTS_YOUTUBE = setOf("youtube.com", "www.youtube.com", "m.youtube.com")
    const val TEXT_ZOOM = 125
    /** Mesma assinatura de uma TV Samsung (Tizen): é o que o youtube.com/tv aceita. */
    const val TV_USER_AGENT = "Mozilla/5.0 (SMART-TV; Linux; Tizen 6.0) AppleWebKit/537.36 (KHTML, like Gecko) 76.0.3809.146/6.0 TV Safari/537.36"

    const val MIN_STEP = 14   // um toque só (como o adb ou um clique rápido) já anda de verdade; a Revisão mediu 4 px com 6 e não chegava a lugar nenhum
    const val MAX_STEP = 64
}
