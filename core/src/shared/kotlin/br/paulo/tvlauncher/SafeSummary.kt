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
