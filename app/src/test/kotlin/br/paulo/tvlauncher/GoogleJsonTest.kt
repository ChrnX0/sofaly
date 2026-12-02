package br.paulo.tvlauncher

import br.paulo.tvlauncher.backup.DriveRegras
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Leitura tipada do Google (login de TV, token, conta e pastas do Drive; GoogleModels, refatoração G, 02/12/2026): a
 * mesma saída do leitor antigo (JSONObject campo a campo, copiado aqui como [Antigo]) nas respostas de exemplo de
 * resources/google (no formato da documentação, valores inventados) e nelas com cada campo usado trocado por um tipo
 * errado, apagado ou null. "lança" = os dois lançam (o tipo da exceção mudou de propósito: o texto vai para a página).
 * Diferenças de propósito, testadas à parte: null num campo de texto conta como ausente, e um código sem device_code é
 * recusado logo.
 */
class GoogleJsonTest {
    private fun recurso(n: String) = javaClass.getResource("/google/$n")!!.readText()

    /** O leitor de antes (LoginGoogle.kt e DriveBackup.kt até 02/12/2026), só a parte que lê. */
    private object Antigo {
        fun codigo(t: String): List<Any> {
            val r = JSONObject(t)
            return listOf(r.getString("user_code"), r.optString("verification_url", "https://www.google.com/device"),
                r.optLong("expires_in", 900).coerceAtMost(1800), r.getString("device_code"), r.optLong("interval", 5).coerceIn(2, 30))
        }
        /** O que o laço e o concluir usam: o erro, e (sem erro) o token de acesso (getString), o de renovação e o escopo. */
        fun token(t: String): List<Any> {
            val o = JSONObject(t)
            val erro = o.optString("error")
            val acesso: Any = if (erro.isEmpty()) runCatching { o.getString("access_token") }.getOrElse { "lança" } else "-"
            return listOf(erro, acesso, o.optString("refresh_token"), DriveRegras.escopoConcedido(o.optString("scope")), DriveRegras.renovacao(o))
        }
        fun usuario(t: String): List<Any> {
            val u = JSONObject(t)
            return listOf(u.optString("email").lowercase(), u.optBoolean("email_verified", false),
                u.optString("given_name").ifBlank { u.optString("name") }, u.optString("picture"))
        }
        fun naLixeira(t: String) = runCatching { JSONObject(t).optBoolean("trashed") }.getOrDefault(true)
        fun primeiroId(t: String) = JSONObject(t).optJSONArray("files")?.optJSONObject(0)?.optString("id")?.takeIf { DriveRegras.idValido(it) }
        fun id(t: String) = JSONObject(t).optString("id").takeIf { DriveRegras.idValido(it) }
    }

    private object Novo {
        fun codigo(t: String): List<Any> = GoogleJson.codigo(t).let { listOf(it.usuario, it.pagina, it.expiraEmS, it.aparelho, it.intervaloS) }
        fun token(t: String): List<Any> {
            val o = GoogleJson.token(t)
            val erro = o.error.orEmpty()
            val acesso: Any = if (erro.isEmpty()) o.accessToken ?: "lança" else "-"
            return listOf(erro, acesso, o.refreshToken.orEmpty(), DriveRegras.escopoConcedido(o.scope.orEmpty()), DriveRegras.renovacao(o.accessToken, o.error))
        }
        fun usuario(t: String): List<Any> = GoogleJson.usuario(t).let {
            listOf(it.email.orEmpty().lowercase(), it.emailVerified == true, it.givenName.orEmpty().ifBlank { it.name.orEmpty() }, it.picture.orEmpty())
        }
    }

    private fun res(f: () -> Any?): String = runCatching(f).fold({ it.toString() }) { "lança" }

    private fun mesmaSaida(caso: String, json: String) {
        assertEquals(caso, res { Antigo.codigo(json) }, res { Novo.codigo(json) })
        assertEquals(caso, res { Antigo.token(json) }, res { Novo.token(json) })
        assertEquals(caso, res { Antigo.usuario(json) }, res { Novo.usuario(json) })
        assertEquals(caso, res { Antigo.naLixeira(json) }, res { GoogleJson.naLixeira(json) })
        assertEquals(caso, res { Antigo.primeiroId(json) }, res { GoogleJson.primeiroId(json)?.takeIf { DriveRegras.idValido(it) } })
        assertEquals(caso, res { Antigo.id(json) }, res { GoogleJson.id(json)?.takeIf { DriveRegras.idValido(it) } })
    }

    private val arquivos = listOf("device-code.json", "token.json", "token-erro.json", "token-renovar-erro.json", "userinfo.json",
        "drive-file.json", "drive-files.json", "drive-created.json")

    @Test fun respostasDeExemplo() {
        assertEquals("[GQVQ-JKEC, https://www.google.com/device, 1800, AH-1Ng2Exemplo, 5]", res { Novo.codigo(recurso("device-code.json")) })
        assertEquals("[, ya29.Exemplo, 1//Exemplo, true, OK]", res { Novo.token(recurso("token.json")) })
        assertEquals(DriveRegras.Renovacao.ENTRAR_DE_NOVO, GoogleJson.token(recurso("token-renovar-erro.json")).let { DriveRegras.renovacao(it.accessToken, it.error) })
        assertEquals("[pessoa.exemplo@example.com, true, Pessoa, https://lh3.googleusercontent.com/a/Exemplo=s96-c]", res { Novo.usuario(recurso("userinfo.json")) })
        assertEquals(false, GoogleJson.naLixeira(recurso("drive-file.json")))
        assertEquals("1PastaExemploXyz", GoogleJson.primeiroId(recurso("drive-files.json")))
        assertEquals("1NovaPastaExemplo123", GoogleJson.id(recurso("drive-created.json")))
        for (n in arquivos) mesmaSaida(n, recurso(n))
    }

    /** Valores do tipo errado; "sumir" apaga o campo (num item de lista, põe null). */
    private val tortos: List<Any> = listOf("", "  ", "x", "12", "0", "-3", "2.9", " 77 ", "true", "TRUE", "False", "null", "invalid_grant",
        "authorization_pending", "https://www.googleapis.com/auth/drive.file", "email profile https://www.googleapis.com/auth/drive.file",
        "1IdValidoExemplo", "UPPER@EXAMPLE.COM", 7, 0, -1, 2.9, 1e3, 5_368_709_120L, true, false, JSONObject().put("id", "1IdValidoExemplo"),
        JSONArray().put(1).put("b"), JSONArray().put(JSONObject().put("id", "1IdValidoExemplo")), JSONArray(), JSONObject(), "sumir")

    private val textos = setOf("user_code", "device_code", "verification_url", "access_token", "refresh_token", "scope", "error", "email",
        "given_name", "name", "picture", "id")

    private fun trocar(raiz: Any, caminho: List<String>, v: Any) {
        val passo = caminho.first(); val resto = caminho.drop(1)
        when (raiz) {
            is JSONObject -> {
                if (passo == "*") { for (k in raiz.keys().asSequence().toList()) trocar(raiz, listOf(k) + resto, v); return }
                if (resto.isEmpty()) { if (v == "sumir") raiz.remove(passo) else raiz.put(passo, v); return }
                raiz.opt(passo)?.let { trocar(it, resto, v) }
            }
            is JSONArray -> {
                val idx = if (passo == "*") (0 until raiz.length()).toList() else listOf(passo.toIntOrNull() ?: return)
                for (i in idx) {
                    if (i >= raiz.length()) continue
                    if (resto.isEmpty()) { if (v == "sumir") raiz.put(i, JSONObject.NULL) else raiz.put(i, v) } else trocar(raiz.get(i), resto, v)
                }
            }
        }
    }

    @Test fun tortosDaoAMesmaSaida() {
        val caminhos = mapOf(
            "device-code.json" to listOf("user_code", "device_code", "verification_url", "expires_in", "interval", "*"),
            "token.json" to listOf("access_token", "refresh_token", "scope", "error", "*"),
            "token-erro.json" to listOf("error", "access_token", "*"),
            "token-renovar-erro.json" to listOf("error", "*"),
            "userinfo.json" to listOf("email", "email_verified", "given_name", "name", "picture", "*"),
            "drive-file.json" to listOf("id", "trashed", "*"),
            "drive-files.json" to listOf("files", "files/0", "files/*", "files/0/id", "files/1/id", "*"),
            "drive-created.json" to listOf("id", "*"))
        var n = 0
        for ((arq, cs) in caminhos) for (c in cs) {
            val p = c.split('/')
            val ehTexto = p.last() in textos || p.last() == "*"
            for (v in tortos + if (ehTexto) emptyList() else listOf<Any>(JSONObject.NULL)) {
                val o = JSONObject(recurso(arq)); trocar(o, p, v)
                mesmaSaida("$arq $c=$v", o.toString()); n++
            }
        }
        assertTrue("só $n variações", n > 1000)
        for (t in listOf("", "{", "[]", "null", "7", "\"x\"", "{}", """{"files":{}}""", """{"files":[1,null,{}]}""", """{"trashed":"x"}"""))
            mesmaSaida(t, t)
    }

    @Test fun diferencasDePropósito() {
        // Antes (org.json do Android): o código "null" era mostrado na TV, o e-mail null virava a conta "null" e o token de acesso
        // null fazia pedir a conta com "Bearer null".
        assertEquals("lança", res { GoogleJson.codigo("""{"user_code":null,"device_code":"d"}""") })
        assertEquals(null, GoogleJson.token("""{"access_token":null}""").accessToken)
        assertEquals(null, GoogleJson.usuario("""{"email":null}""").email)
        // Sem device_code: antes a sessão abria e só depois o getString lançava (sessão órfã); agora lança antes de abrir.
        assertEquals("lança", res { GoogleJson.codigo("""{"user_code":"U"}""") })
    }
}
