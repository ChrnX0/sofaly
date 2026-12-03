package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Porta única do texto para o JSON tipado (rodada 25, 02/12/2026): uma resposta inteira só vira árvore pelo
 * [br.paulo.tvlauncher.weather.ApiJson.parse], que aceita BOM, lixo depois do valor e o resto que o JSONObject(texto) de
 * antes aceitava. `parseToJsonElement`/`decodeFromString` direto no texto recusava isso e a resposta virava "sem dados".
 */
class JsonGateTest {
    /** Quem ainda lê o texto direto, e por quê. */
    private val excecoes = mapOf(
        "ApiJson.kt" to "a própria porta",
        "MetModels.kt" to "MET: JSON fora da norma recusado de propósito (#1018)",
        "WeatherApiModels.kt" to "WeatherAPI: JSON fora da norma recusado de propósito (#1018, WeatherApiSourceTest.jsonForaDaNormaRecusado)",
    )

    private val proibido = Regex("""\.(parseToJsonElement|decodeFromString)\s*[(<]""")

    private fun achados() = CodeSource.all().flatMap { f ->
        f.readLines().mapIndexedNotNull { i, l ->
            val t = l.trimStart()
            if (t.startsWith("//") || t.startsWith("*")) null
            else if (proibido.containsMatchIn(l)) f.name to "${f.name}:${i + 1}: $t" else null
        }
    }.toList()

    @Test fun textoSoPeloApiJsonParse() {
        val fora = achados().filter { it.first !in excecoes }.map { it.second }
        assertTrue("Leia o texto com ApiJson.parse (aceita BOM e lixo depois, como o org.json):\n" + fora.joinToString("\n"), fora.isEmpty())
    }

    @Test fun excecaoSemUsoSaiDaLista() {
        assertEquals("exceção que não lê mais o texto direto: tire da lista", emptySet<String>(), excecoes.keys - achados().map { it.first }.toSet())
    }
}
