package br.paulo.tvlauncher

/**
 * O que um erro pode deixar no log: o tipo, onde começou no nosso código e o tipo das causas. NUNCA a mensagem nem o
 * `toString()`: ali vêm a URL com usuário e senha (lista IPTV, OkHttp), o JSON inteiro que não deu para ler e nomes de
 * rede. Não há limpador que ache todo segredo num texto livre, então o texto não entra. `ThrowableLogGateTest` cobra.
 *
 * Ex.: "SocketException em PlayerCarga.abrir:517 < ErrnoException".
 */
fun Throwable.safeSummary(): String =
    generateSequence(this) { e -> e.cause?.takeIf { it !== e } }.take(3).joinToString(" < ") { e ->
        val f = e.stackTrace.firstOrNull { it.className.startsWith("br.paulo.") } ?: e.stackTrace.firstOrNull()
        e.javaClass.simpleName + (f?.let { " em ${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" } ?: "")
    }

/*
 * Onde a mensagem do erro ajuda (arquivo de queda na própria TV, respostas do painel e do MCP a quem pediu), ela fica,
 * mas passa por [redactSecrets]. No logcat continua valendo o [safeSummary], sem mensagem nenhuma.
 */
private val URL = Regex("""\b([a-zA-Z][a-zA-Z0-9+.-]*)://([^\s"'<>]*)""")
/** "usuario:senha@servidor" sem esquema na frente. */
private val LOGIN_AT = Regex("""(?<![\w/])[^\s/@"':=]+:[^\s/@"']+@(?=[\w\[])""")
/** Caminho Xtream sem servidor na frente: /live/usuario/senha/123.ts */
private val XTREAM_PATH = Regex("""/(live|movie|series|timeshift)/[^\s"'/]+/[^\s"'/]+""")
/** `password=x` numa query solta e `"password":"x"` num JSON que o org.json repete inteiro na mensagem. */
// Valor entre aspas sai inteiro (senha com espaço, &, vírgula ou aspas escapadas); sem aspas, até o próximo separador.
private val SECRET_FIELD = Regex("""(?i)(password|passwd|senha|pwd|username|token|secret|api_?key)(["']?\s*[=:]\s*)("(?:\\.|[^"\\])*"?|'[^']*'?|[^&\s"',}]+)""")

/**
 * O texto sem segredo: de toda URL sobram o esquema e o servidor (saem usuário, senha, caminho e parâmetros), e o valor
 * de campo com cara de senha vira "…". Texto sem nada disso volta igual.
 */
fun String.redactSecrets(): String {
    val semUrl = URL.replace(replace("\\/", "/")) { m ->
        val (esquema, resto) = m.destructured
        var servidor = resto.takeWhile { it != '/' && it != '?' && it != '#' }
        // Senha com "/", "?" ou "#" sem codificar corta o pedaço antes do @: o que sobrou não é porta, é senha.
        val arroba = servidor.lastIndexOf('@')
        if (arroba >= 0) servidor = servidor.substring(arroba + 1)
        else if ('@' in resto && !servidor.startsWith("[") && servidor.substringAfter(':', "").any { !it.isDigit() }) servidor = "…"
        "$esquema://" + servidor.trimEnd('.', ',', ';', ':', ')', '}')
    }
    return SECRET_FIELD.replace(XTREAM_PATH.replace(LOGIN_AT.replace(semUrl, "")) { "/${it.groupValues[1]}/…" }) {
        val aspas = it.groupValues[3].first().takeIf { c -> c == '"' || c == '\'' }?.toString().orEmpty()
        it.groupValues[1] + it.groupValues[2] + aspas + "…" + aspas
    }
}

/** Resposta JSON do painel ou do MCP: os campos de erro passam por [redactSecrets]; o resto não muda. */
fun org.json.JSONObject.redactErrors(): org.json.JSONObject {
    for (campo in listOf("erro", "erroCasa")) (opt(campo) as? String)?.let { put(campo, it.redactSecrets()) }
    return this
}
