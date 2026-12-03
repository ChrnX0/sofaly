package br.paulo.tvlauncher

import br.paulo.tvlauncher.backup.NuvemJson
import br.paulo.tvlauncher.listen.RadioBrowserJson
import br.paulo.tvlauncher.player.AddonsProtocolo
import br.paulo.tvlauncher.player.Series
import br.paulo.tvlauncher.player.Vod
import br.paulo.tvlauncher.weather.ApiJson
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * [ApiJson.parse], a porta única do texto para o JSON tipado (rodada 25, 02/12/2026): aceita o que o JSONObject(texto)/
 * JSONArray(texto) do Android aceitava e o kotlinx sozinho recusava (BOM, lixo depois do valor, escapes e separadores
 * do org.json). Cada moldura é conferida contra o próprio org.json (o leitor de antes) e contra a leitura sem moldura.
 */
class ApiJsonTest {
    private fun recurso(n: String) = javaClass.getResource(n)!!.readText()

    /** Molduras que o JSONObject(texto) de antes aceitava em volta de um JSON bom. */
    private val molduras: List<Pair<String, (String) -> String>> = listOf(
        "BOM" to { t -> "\uFEFF" + t },
        "BOM e espaço" to { t -> "\uFEFF \n" + t + "\r\n" },
        "comentário HTML depois" to { t -> "$t <!-- 0.12s -->" },
        "segundo objeto depois" to { t -> "$t{\"erro\":1}" },
        "NUL depois" to { t -> t + "\u0000" },
        "aviso do PHP depois" to { t -> "$t\n<br />\n<b>Warning</b>: x in /var/www/a.php on line 9<br />" },
    )

    @Test fun molduraNaoMudaALeitura() {
        for (n in listOf("/xtream/vod-info.json", "/xtream/vod-info-pobre.json", "/xtream/series-info.json", "/xtream/series-info-lista.json")) {
            val t = recurso(n)
            val limpo = ApiJson.parse(t)
            for ((nome, m) in molduras) {
                val emoldurado = m(t)
                assertNotNull("$n $nome: o leitor de antes aceitava", JSONObject(emoldurado))
                assertEquals("$n $nome", limpo, ApiJson.parse(emoldurado))
                assertEquals("$n $nome", Vod.lerFicha(t), Vod.lerFicha(emoldurado))
                assertEquals("$n $nome", Series.lerFicha(t), Series.lerFicha(emoldurado))
            }
        }
    }

    @Test fun fichaDoXtreamComBomTemTemporadas() {
        // O caso do defeito: painel em PHP com BOM. Antes da porta única a série vinha sem temporadas (null).
        val s = Series.lerFicha("\uFEFF" + recurso("/xtream/series-info.json"))!!
        assertEquals(listOf(0, 1, 2), s.temporadas.keys.toList())
        assertEquals(603, Vod.lerFicha("\uFEFF" + recurso("/xtream/vod-info.json"))!!.tmdb)
    }

    @Test fun oQueOOrgJsonAceitavaPelaVolta() {
        // Escapes, aspas simples, `;` e `=>` como separador e comentários: o kotlinx recusa, o org.json lia.
        val casos = listOf(
            """{"plot":"It\'s","a":1}""",
            """{'plot':'x';"a"=>1}""",
            """{"a":1, /* c */ "plot":"x" # fim
            }""",
        )
        for (c in casos) {
            val antigo = JSONObject(c)
            val novo = ApiJson.parse(c) as JsonObject
            assertEquals(c, antigo.keys().asSequence().toList(), novo.keys.toList())
            assertEquals(c, antigo.optString("plot"), novo["plot"]!!.jsonPrimitive.content)
        }
    }

    @Test fun numerosPelaVoltaComoOAndroid() {
        // 12.0 fica "12.0" (o opt(k).toString() de antes); inteiro grande exato; null é null.
        val o = ApiJson.parse("\uFEFF{\"d\":12.0,\"l\":9007199254740993,\"i\":7,\"n\":null,\"b\":true,\"s\":\"x\",\"v\":[1,{}]} lixo") as JsonObject
        val antigo = JSONObject("\uFEFF{\"d\":12.0,\"l\":9007199254740993,\"i\":7,\"n\":null,\"b\":true,\"s\":\"x\",\"v\":[1,{}]} lixo")
        assertEquals(antigo.opt("d").toString(), o["d"]!!.jsonPrimitive.content)
        assertEquals("9007199254740993", o["l"]!!.jsonPrimitive.content)
        assertEquals("7", o["i"]!!.jsonPrimitive.content)
        assertEquals(kotlinx.serialization.json.JsonNull, o["n"])
        assertEquals(JsonPrimitive(true), o["b"])
        assertEquals(JsonPrimitive("x"), o["s"])
        assertEquals(2, (o["v"] as JsonArray).size)
    }

    @Test fun oQueOKotlinxLiaSaiIgual() {
        // Sem moldura nada passa pela volta: o mesmo resultado do kotlinx puro, número como foi escrito.
        for (t in listOf("""{"a":12.0,"b":"x"}""", "[1,2.50,null]", "7", "\"x\"", recurso("/xtream/series-info.json")))
            assertEquals(t, ApiJson.json.parseToJsonElement(t), ApiJson.parse(t))
    }

    @Test fun lixoContinuaRecusado() {
        // Nunca vira objeto nem lista: lança (quem chama trata, como tratava o JSONException) ou, no modo leniente do
        // kotlinx (já antes desta porta), vira um texto solto, que todo leitor recusa como antes.
        for (t in listOf("", "  ", "<html><body>502</body></html>", "Bad Gateway", "{", "[1,", "\uFEFF", "{\"a\":}", "<html>{\"a\":1}")) {
            val v = try {
                ApiJson.parse(t)
            } catch (e: Exception) {
                null
            }
            assertTrue("virou objeto/lista: $t", v !is JsonObject && v !is JsonArray)
        }
        assertEquals(null, Vod.lerFicha("<html><body>502</body></html>"))
    }

    @Test fun aninhamentoAbsurdoNaoDerrubaComErro() {
        // Fundo demais (quebrado ou não) estoura a pilha do kotlinx e do org.json: vira exceção comum (quem chama já pega).
        for (t in listOf("[".repeat(200_000) + "x,,", "[".repeat(200_000) + "]".repeat(200_000), "{\"a\":".repeat(100_000) + "1")) {
            try {
                ApiJson.parse(t); fail("aceitou")
            } catch (e: Exception) {
                // ok
            }
        }
    }

    @Test fun leitoresTipadosPassamPelaPorta() {
        val manifesto = """{"id":"org.exemplo","version":"1.0.0","name":"Exemplo","types":["movie"],"resources":["stream"]}"""
        assertTrue(AddonsProtocolo.lerManifesto("\uFEFF$manifesto\n<!-- cache -->") is AddonsProtocolo.Leitura.Ok)
        assertEquals("A", NuvemJson.raiz("\uFEFF{\"access_token\":\"A\"}")["access_token"]!!.jsonPrimitive.content)
        assertEquals(1, RadioBrowserJson.list<kotlinx.serialization.json.JsonObject>("\uFEFF[{\"name\":\"r\"}] ").size)
        assertEquals(JSONArray("\uFEFF[1] x").length(), (ApiJson.parse("\uFEFF[1] x") as JsonArray).size)
    }
}
