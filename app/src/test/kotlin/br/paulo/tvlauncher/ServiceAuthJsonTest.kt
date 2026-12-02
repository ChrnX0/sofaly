package br.paulo.tvlauncher

import br.paulo.tvlauncher.player.ServicosFilmes
import br.paulo.tvlauncher.player.ServicosFilmes.Codigo
import br.paulo.tvlauncher.player.ServicosFilmes.Espera
import br.paulo.tvlauncher.player.ServicosFilmes.Motivo
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Leitura tipada do login e da conta do Trakt, Simkl e MDBList (ServiceAuthModels, refatoração G, 02/12/2026): a mesma
 * saída do leitor antigo (JSONObject campo a campo, copiado aqui como [Antigo]) nas respostas de exemplo de
 * resources/servicos (no formato das documentações, valores inventados) e nelas com cada campo usado trocado por um tipo
 * errado, apagado ou null. Diferença de propósito, testada à parte: null num campo de texto conta como ausente.
 */
class ServiceAuthJsonTest {
    private fun recurso(n: String) = javaClass.getResource("/servicos/$n")!!.readText()

    /** O leitor de antes, sem mudar uma linha (ServicosFilmes.kt até 02/12/2026). */
    private object Antigo {
        fun traktLerCodigo(json: String): Codigo? = runCatching {
            val o = JSONObject(json)
            Codigo(o.getString("user_code"), o.optString("verification_url", "https://trakt.tv/activate"), o.getString("device_code"),
                o.optInt("expires_in", 600), o.optInt("interval", 5).coerceIn(1, 60))
        }.getOrNull()?.takeIf { it.codigoUsuario.isNotBlank() && it.codigoAparelho.isNotBlank() && it.url.startsWith("https://") }

        fun lerToken(json: String, agoraMs: Long): Espera.Token? = runCatching {
            val o = JSONObject(json)
            val acesso = o.getString("access_token").takeIf { it.isNotBlank() } ?: return null
            val exp = o.optLong("expires_in", 0).takeIf { it > 0 }
            val criado = o.optLong("created_at", 0).takeIf { it > 0 }?.times(1000) ?: agoraMs
            Espera.Token(acesso, o.optString("refresh_token").takeIf { it.isNotBlank() && it != "null" }, exp?.let { criado + it * 1000 })
        }.getOrNull()

        fun traktLerUsuario(json: String): String? = runCatching {
            val u = JSONObject(json).getJSONObject("user")
            u.optString("username").ifBlank { u.optString("name") }
        }.getOrNull()?.takeIf { it.isNotBlank() }?.take(60)

        fun simklLerCodigo(json: String): Codigo? = runCatching {
            val o = JSONObject(json)
            val url = o.optString("verification_uri").ifBlank { "https://simkl.com/pin" }
            val completa = o.optString("verification_uri_complete").takeIf { it.startsWith("https://") }
            Codigo(o.getString("user_code"), url, o.getString("device_code"), o.optInt("expires_in", 900), o.optInt("interval", 5).coerceIn(1, 60), completa)
        }.getOrNull()?.takeIf { it.codigoUsuario.isNotBlank() && it.codigoAparelho.isNotBlank() && it.url.startsWith("https://") }

        fun simklErro(json: String): String = runCatching { JSONObject(json).optString("error") }.getOrNull().orEmpty()

        fun simklLerUsuario(json: String): String? = runCatching { JSONObject(json).getJSONObject("user").optString("name") }
            .getOrNull()?.takeIf { it.isNotBlank() && it != "null" }?.take(60)

        fun mdblistLerUsuario(json: String): String? = runCatching {
            val o = JSONObject(json)
            listOf("name", "username", "user_name").map { o.optString(it) }.firstOrNull { it.isNotBlank() && it != "null" }
        }.getOrNull()?.take(60)
    }

    private fun token(t: Espera.Token?) = t?.let { listOf(it.acesso, it.renovar, it.expiraEmMs) }

    /** O motivo da espera do Simkl num 400 (o único caminho que lê o corpo além do token). */
    private fun esperaSimkl(e: Espera): String = when (e) {
        is Espera.Fim -> "fim ${e.motivo}"; is Espera.Token -> "token"; else -> e.javaClass.simpleName
    }

    private fun esperaAntiga(erro: String): String = when (erro) {
        "authorization_pending" -> "Pendente"; "slow_down" -> "MaisDevagar"; "expired_token" -> "fim ${Motivo.VENCEU}"
        "access_denied" -> "fim ${Motivo.RECUSADO}"; "invalid_client" -> "fim ${Motivo.INVALIDO}"; else -> "fim ${Motivo.ERRO}"
    }

    private fun mesmaSaida(caso: String, json: String) {
        assertEquals(caso, Antigo.traktLerCodigo(json), ServicosFilmes.traktLerCodigo(json))
        assertEquals(caso, Antigo.simklLerCodigo(json), ServicosFilmes.simklLerCodigo(json))
        for (agora in listOf(0L, 1_700_000_000_000L)) assertEquals(caso, token(Antigo.lerToken(json, agora)), token(ServicosFilmes.lerToken(json, agora)))
        assertEquals(caso, Antigo.traktLerUsuario(json), ServicosFilmes.traktLerUsuario(json))
        assertEquals(caso, Antigo.simklLerUsuario(json), ServicosFilmes.simklLerUsuario(json))
        assertEquals(caso, Antigo.mdblistLerUsuario(json), ServicosFilmes.mdblistLerUsuario(json))
        assertEquals(caso, esperaAntiga(Antigo.simklErro(json)), esperaSimkl(ServicosFilmes.simklLerEspera(400, json, 0)))
    }

    private val arquivos = listOf("trakt-code.json", "simkl-code.json", "token.json", "trakt-settings.json", "simkl-settings.json",
        "mdblist-user.json", "simkl-error.json")

    @Test fun respostasDeExemplo() {
        val t = ServicosFilmes.traktLerCodigo(recurso("trakt-code.json"))!!
        assertEquals("5055CC52", t.codigoUsuario); assertEquals("https://trakt.tv/activate/5055CC52", t.urlQr)
        assertEquals("https://simkl.com/pin/BDWP-HQPK", ServicosFilmes.simklLerCodigo(recurso("simkl-code.json"))!!.urlQr)
        val tk = ServicosFilmes.lerToken(recurso("token.json"), 0)!!
        assertEquals((1_487_889_741L + 7_776_000L) * 1000, tk.expiraEmMs)
        assertEquals("exemplo", ServicosFilmes.traktLerUsuario(recurso("trakt-settings.json")))
        assertEquals("exemplo", ServicosFilmes.simklLerUsuario(recurso("simkl-settings.json")))
        assertEquals("exemplo", ServicosFilmes.mdblistLerUsuario(recurso("mdblist-user.json")))   // name vazio: vale o username
        assertTrue(ServicosFilmes.simklLerEspera(400, recurso("simkl-error.json"), 0) is Espera.Pendente)
        for (n in arquivos) mesmaSaida(n, recurso(n))
    }

    /** Valores do tipo errado; "sumir" apaga o campo. */
    private val tortos: List<Any> = listOf("", "  ", "x", "12", "0", "-3", "2.9", " 77 ", "12.7", "true", "FALSE", "null", "https://exemplo.invalid/a",
        "http://exemplo.invalid/a", "authorization_pending", "slow_down", "expired_token", "access_denied", "invalid_client", 7, 0, -1, 2.9, 1e3,
        1_487_889_741L, true, false, JSONObject().put("name", "x"), JSONObject().put("username", "y"), JSONArray().put(1).put("b"), JSONArray(),
        JSONObject(), "sumir")

    private val textos = setOf("user_code", "device_code", "verification_url", "verification_uri", "verification_uri_complete", "access_token",
        "refresh_token", "username", "name", "user_name", "error")

    private fun trocar(o: JSONObject, caminho: List<String>, v: Any) {
        val passo = caminho.first(); val resto = caminho.drop(1)
        if (resto.isEmpty()) { if (v == "sumir") o.remove(passo) else o.put(passo, v); return }
        (o.opt(passo) as? JSONObject)?.let { trocar(it, resto, v) }
    }

    @Test fun tortosDaoAMesmaSaida() {
        val caminhos = mapOf(
            "trakt-code.json" to listOf("user_code", "device_code", "verification_url", "expires_in", "interval"),
            "simkl-code.json" to listOf("user_code", "device_code", "verification_uri", "verification_uri_complete", "expires_in", "interval"),
            "token.json" to listOf("access_token", "refresh_token", "expires_in", "created_at"),
            "trakt-settings.json" to listOf("user", "user.username", "user.name"),
            "simkl-settings.json" to listOf("user", "user.name"),
            "mdblist-user.json" to listOf("name", "username", "user_name"),
            "simkl-error.json" to listOf("error"))
        var n = 0
        for ((arq, cs) in caminhos) for (c in cs) {
            val ehTexto = c.substringAfterLast('.') in textos
            for (v in tortos + if (ehTexto) emptyList() else listOf(JSONObject.NULL)) {
                val o = JSONObject(recurso(arq)); trocar(o, c.split('.'), v)
                mesmaSaida("$arq $c=$v", o.toString()); n++
            }
        }
        assertTrue("só $n variações", n > 700)
        for (t in listOf("", "{", "[]", "[1]", "null", "7", "\"x\"", "{}", """{"user":[]}""", """{"user":"x"}""", """{"user":{}}"""))
            mesmaSaida(t, t)
    }

    @Test fun nullDeTextoContaComoAusenteDePropósito() {
        // Antes (org.json do Android): o código "null" virava um código válido, o token "null" entrava e a conta se chamava "null".
        assertNull(ServicosFilmes.traktLerCodigo("""{"device_code":"d","user_code":null}"""))
        assertEquals("https://trakt.tv/activate", ServicosFilmes.traktLerCodigo("""{"device_code":"d","user_code":"U","verification_url":null}""")!!.url)
        assertNull(ServicosFilmes.lerToken("""{"access_token":null}""", 0))
        assertEquals("nome", ServicosFilmes.traktLerUsuario("""{"user":{"username":null,"name":"nome"}}"""))
    }
}
