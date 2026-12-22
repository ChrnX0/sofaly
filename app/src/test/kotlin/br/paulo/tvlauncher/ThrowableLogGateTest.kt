package br.paulo.tvlauncher

import android.util.Log
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowLog
import java.io.File
import java.io.IOException

/** Nenhum log leva o texto de um erro: nele vêm URL com usuário e senha, JSON de conta, nome de rede. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class ThrowableLogGateTest {
    private val url = "http://fulano:SENHA123@lista.exemplo.com:8080/get.php?username=fulano&password=SENHA123"
    private fun semSegredo(texto: String) {
        for (pedaco in listOf("SENHA123", "fulano", "exemplo.com", "get.php")) assertTrue(texto, pedaco !in texto)
    }

    @Test fun summaryHasTypeAndOriginButNoText() {
        val resumo = RuntimeException("falhou em $url", IOException(url)).safeSummary()
        semSegredo(resumo)
        assertTrue(resumo, "RuntimeException em ThrowableLogGateTest." in resumo)
        assertTrue(resumo, "< IOException" in resumo)
    }

    @Test fun causeCycleEnds() {
        val a = RuntimeException(url)
        a.initCause(IOException(url, a))
        semSegredo(a.safeSummary())
    }

    @Test fun backgroundTaskFailureLogsNoUrl() {
        ShadowLog.clear()
        kotlinx.coroutines.runBlocking { Fundo.rodar("guia") { throw IllegalStateException(url) }.join() }
        val avisos = ShadowLog.getLogs().filter { it.type == Log.WARN && "guia" in it.msg }
        assertEquals(1, avisos.size)
        semSegredo(avisos[0].msg + (avisos[0].throwable?.toString() ?: ""))
    }

    /** Varre o código do app: `$e`, `${e.message}` ou o erro como 3º argumento numa linha de log derrubam o teste. */
    @Test fun noLogCallInTheSourcesCarriesTheErrorText() {
        val raiz = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").exists() }
        val chamada = Regex("""\bLog\.[vdiwe]\(|\b(anotar|note|registro)\(""")
        val proibido = listOf(
            Regex("""\$((e|ex)\b|\{(e|ex)\})"""),                                     // o toString() leva a mensagem
            Regex("""\$\{(e|it|t|ex)\.(message|localizedMessage|stackTraceToString)"""),
            Regex("""\bLog\.[vdiwe]\([^()]*"[^"]*",\s*(e|it|t|ex|erro|falha)\)"""),           // imprime mensagem e pilha
        )
        // `it`/`t` também são textos e números comuns: só valem como erro dentro de um onFailure ou de um catch (t: ...).
        val itDeErro = Regex("""onFailure\b.*\$(it\b|\{it\})|catch\s*\(\s*t\s*:.*\$(t\b|\{t\})""")
        // `e` que é número: o código dos avisos do NSD e o episódio em "T3E4".
        val numero = Regex("""Failed\([^)]*e: Int|E\$[e]: """)
        val fontes = (listOf("app", "core", "celular") + File(raiz, "modules").list().orEmpty().map { "modules/$it" })
            .flatMap { m -> listOf("src/main", "src/shared").map { File(raiz, "$m/$it") } }
            .flatMap { pasta -> pasta.walk().filter { it.extension == "kt" || it.extension == "java" }.toList() }
        assertTrue("achei só ${fontes.size} fontes", fontes.size > 300)
        val achados = fontes.flatMap { f ->
            f.readLines().mapIndexedNotNull { i, linha ->
                val ruim = chamada.containsMatchIn(linha) && !numero.containsMatchIn(linha) &&
                    (proibido.any { it.containsMatchIn(linha) } || itDeErro.containsMatchIn(linha))
                if (ruim) "${f.relativeTo(raiz)}:${i + 1}: ${linha.trim()}" else null
            }
        }
        assertTrue("use safeSummary():\n" + achados.joinToString("\n"), achados.isEmpty())
    }
}
