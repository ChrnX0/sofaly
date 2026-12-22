package br.paulo.tvlauncher

import br.paulo.tvlauncher.observer.RegistroErros
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** Arquivo de queda, painel e MCP guardam a mensagem do erro, sem usuário, senha, caminho nem parâmetros das URLs. */
class RedactSecretsTest {
    private fun semSegredo(texto: String) {
        for (pedaco in listOf("fulano", "SENHA123", "get.php", "/live/fulano", "token=")) assertTrue(texto, pedaco !in texto)
    }

    @Test fun xtreamUrlKeepsOnlySchemeAndHost() {
        assertEquals(
            "falhou em http://lista.exemplo.com:8080 (timeout)",
            "falhou em http://lista.exemplo.com:8080/get.php?username=fulano&password=SENHA123 (timeout)".redactSecrets(),
        )
        assertEquals("http://lista.exemplo.com:8080", "http://lista.exemplo.com:8080/live/fulano/SENHA123/42.ts".redactSecrets())
    }

    @Test fun credentialsBeforeAtLeave() {
        assertEquals("https://exemplo.com", "https://fulano:SENHA123@exemplo.com/feed?token=abc".redactSecrets())
        assertEquals("rtsp://camera:554", "rtsp://fulano:SEN@HA123@camera:554/1".redactSecrets())
        semSegredo("http://fulano:SE/NHA123@exemplo.com/x".redactSecrets())
        assertEquals("login exemplo.com:21 recusado", "login fulano:SENHA123@exemplo.com:21 recusado".redactSecrets())
    }

    @Test fun textWithoutSecretStaysTheSame() {
        for (t in listOf("sem espaço livre", "Unable to resolve host \"lista.exemplo.com\": No address",
            "at br.paulo.tvlauncher.Fundo.protegido(Fundo.kt:68)", "java.lang.Object@1a2b3c")) assertEquals(t, t.redactSecrets())
    }

    /** O org.json repete o texto lido: com as barras escapadas e o usuário e a senha em campos. */
    @Test fun brokenJsonEchoLosesSecrets() {
        val erro = runCatching {
            JSONObject("""{"url":"http:\/\/fulano:SENHA123@exemplo.com\/get.php","username":"fulano","password":"SENHA123" x""")
        }.exceptionOrNull()!!
        semSegredo(erro.message!!.redactSecrets())
    }

    @Test fun quotedPasswordLeavesWhole() {
        assertEquals("""{"password":"…","a":1}""", """{"password":"alpha beta&gamma,\"delta}","a":1}""".redactSecrets())
        assertEquals("""x "senha":"…"""", """x "senha":"sem fechar, resto""".redactSecrets())
        assertEquals("password='…' token=…&a=1", "password='alpha beta' token=abc&a=1".redactSecrets())
    }

    @Test fun crashFileKeepsMessageWithoutSecrets() {
        val url = "http://exemplo.com/live/fulano/SENHA123/42.ts"
        val texto = RegistroErros.montarTexto(0, "1 (1)", "aparelho", "guia",
            RuntimeException("não abriu $url", IOException("recusado: $url")))
        semSegredo(texto)
        assertTrue(texto, "IOException: recusado: http://exemplo.com" in texto)
    }

    @Test fun errorAnswerIsRedactedAndOtherFieldsStay() {
        val o = JSONObject().put("erro", "http://fulano:SENHA123@exemplo.com/a").put("url", "http://exemplo.com/a").redactErrors()
        assertEquals("http://exemplo.com", o.getString("erro"))
        assertEquals("http://exemplo.com/a", o.getString("url"))
    }
}
