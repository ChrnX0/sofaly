package br.paulo.tvlauncher

import android.util.Log

/**
 * Manda a falha de um `runCatching` para o log e devolve o mesmo [Result], para o `getOrNull()`/`getOrDefault()` que
 * vem depois continuar valendo igual. Antes, a fonte quebrada sumia calada e ninguém sabia por que a linha não
 * aparecia na tela. Só o tipo do erro vai para o log, NUNCA a mensagem: o org.json do Android põe o texto inteiro que
 * não conseguiu ler dentro da mensagem da JSONException, e o OkHttp põe o endereço (com usuário e senha).
 *
 * O `Log.w` fica dentro de um try: em teste JVM puro o Log do Android não está mockado e estoura RuntimeException.
 */
fun <T> Result<T>.logFailure(tag: String, nome: String): Result<T> = onFailure {
    try {
        Log.w(tag, "$nome: ${it::class.java.simpleName}")
    } catch (_: RuntimeException) {
        // Sem Log do Android (teste JVM): nada a fazer.
    }
}
