package br.paulo.tvlauncher

import br.paulo.tvlauncher.player.M3u
import br.paulo.tvlauncher.player.Xtream
import java.net.URI
import java.util.Random
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Testes de propriedade do leitor Xtream (10/12/2026): em vez de exemplos escolhidos à mão, milhares de entradas geradas
 * com semente fixa, conferindo regras que valem para QUALQUER entrada (ex.: "usuário e senha dão a volta pelo endereço",
 * "nenhum canal sai com número repetido"). Reproduzível: cada caso usa Random(SEMENTE + n); a mensagem de falha traz n.
 */
class XtreamPropriedadesTest {
    private companion object { const val SEMENTE = 20261210L }

    private fun rnd(n: Int) = Random(SEMENTE * 31 + n)
    private fun <T> Random.um(vararg v: T): T = v[nextInt(v.size)]

    private val conta = Xtream.Conta("http://srv:8080", "u", "p")

    /** Texto com os caracteres que mais quebram endereços; sem meio-par de substituto (UTF-8 não o leva). */
    private fun textoDificil(r: Random, min: Int): String {
        val atoms = listOf("a", "Z", "0", " ", "+", "%", "%41", "&", "=", "#", "?", "/", "\\", ":", "@", "é", "ç", "日", "😀", "\"", "'", ".", "-", "_", "~")
        val n = min + r.nextInt(12)
        return (0 until n).joinToString("") { atoms[r.nextInt(atoms.size)] }
    }

    // ------------------------------------------------------------------ endereços

    @Test fun usuarioESenhaDaoAVoltaPeloEnderecoDaLista() {
        for (n in 0 until 3000) {
            val r = rnd(n)
            val u = textoDificil(r, 1); val s = textoDificil(r, 1)
            val c = Xtream.Conta(r.um("http://srv", "https://srv.tv:8443", "http://10.0.0.1:80/painel"), u, s)
            // o mesmo endereço que os vendedores mandam: get.php com usuário e senha
            val link = "${c.servidor}/get.php?username=${java.net.URLEncoder.encode(u, "UTF-8")}&password=${java.net.URLEncoder.encode(s, "UTF-8")}&type=m3u_plus"
            assertEquals("caso $n: $link", c, Xtream.contaDaLista(link))
        }
    }

    @Test fun urlDoCanalTemSempreOsMesmosPedacosDeCaminho() {
        for (n in 0 until 3000) {
            val r = rnd(1_000 + n)
            val c = Xtream.Conta("http://srv:8080", textoDificil(r, 1), textoDificil(r, 1))
            val id = textoDificil(r, 1)
            val url = Xtream.urlCanal(c, id, r.um("ts", "m3u8", "outro"))
            val caminho = URI(url).rawPath.split('/')
            // ["", "live", usuario, senha, "<id>.ts|m3u8"]: usuário, senha ou id com "/" não podem abrir pedaço novo
            assertEquals("caso $n: $url", 5, caminho.size)
            assertTrue("caso $n: $url", caminho[4].endsWith(".ts") || caminho[4].endsWith(".m3u8"))
        }
    }

    @Test fun urlDaApiNuncaGanhaParametroDeFora() {
        for (n in 0 until 3000) {
            val r = rnd(2_000 + n)
            val c = Xtream.Conta("http://srv", textoDificil(r, 1), textoDificil(r, 1))
            val url = Xtream.urlApi(c, "get_live_streams", mapOf("stream_id" to textoDificil(r, 1)))
            val pares = URI(url).rawQuery.split('&')
            assertEquals("caso $n: $url", listOf("username", "password", "action", "stream_id"), pares.map { it.substringBefore('=') })
        }
    }

    @Test fun servidorDigitadoSaiLimpoEEstavel() {
        for (n in 0 until 3000) {
            val r = rnd(3_000 + n)
            val digitado = r.um("", "http://", "https://", "HTTP://") +
                r.um("srv.tv", "10.0.0.1", "srv.tv:8080", "a-b.c.d") +
                r.um("", "/", "//", "/player_api.php", "/get.php", "/painel", "/painel/", "/c/") +
                r.um("", "?username=a&password=b", "?x=1")
            val s = Xtream.normalizarServidor(" $digitado ") ?: continue
            assertFalse("caso $n: sobrou '/' no fim: $s", s.endsWith("/"))
            assertFalse("caso $n: sobrou '?': $s", '?' in s)
            assertFalse("caso $n: sobrou player_api.php: $s", s.endsWith("player_api.php"))
            // o que sai é aceito de novo sem mudar (digitar duas vezes dá o mesmo servidor)
            assertEquals("caso $n: $s", s, Xtream.normalizarServidor(s))
        }
    }

    // ------------------------------------------------------------------ situação da conta

    private fun valorSolto(r: Random): Any? = when (r.nextInt(9)) {
        0 -> null; 1 -> JSONObject.NULL; 2 -> r.nextInt(50) - 5; 3 -> r.nextLong()
        4 -> "${r.nextInt(2_000_000_000)}"; 5 -> "${r.nextInt(100)}.5"; 6 -> "abc"; 7 -> true
        else -> JSONArray().put(1)
    }

    @Test fun situacaoDaContaNuncaQuebraEOsNumerosFicamEmFaixa() {
        for (n in 0 until 5000) {
            val r = rnd(4_000 + n)
            val u = JSONObject()
            for (k in listOf("auth", "status", "exp_date", "max_connections", "active_cons", "username", "created_at", "is_trial", "message", "allowed_output_formats"))
                if (r.nextInt(4) != 0) u.put(k, valorSolto(r))
            val json = JSONObject().put("user_info", u).toString()
            val s = Xtream.lerSituacao(json)
            assertNotNull("caso $n: $json", s)
            s!!
            s.expiraEm?.let { assertTrue("caso $n: expiraEm $it", it in 1 until 95_617_584_000L) }
            s.criadaEm?.let { assertTrue("caso $n: criadaEm $it", it in 1 until 95_617_584_000L) }
            assertTrue("caso $n: usuario longo", s.usuario.length <= 80)
            assertTrue("caso $n: mensagem longa", s.mensagem.length <= 200)
            // sem auth = 1 a conta nunca está ativa, diga o status o que disser
            if (u.optString("auth", "0").trim() != "1") assertFalse("caso $n: $json", s.ativa)
        }
    }

    @Test fun respostaQueNaoEXtreamEhRecusadaSemErro() {
        for (n in 0 until 2000) {
            val r = rnd(5_000 + n)
            val lixo = r.um("", "<html>erro</html>", "[]", "null", "{", "{\"user_info\":[]}", "{\"user_info\":null}", "\u0000", "{\"x\":1}", textoDificil(r, 0))
            assertNull("caso $n: $lixo", Xtream.lerSituacao(lixo))
            Xtream.lerCategorias(lixo)
            Xtream.lerCanais(lixo, conta)
        }
    }

    @Test fun dataDoPainelSoSaiEmSegundosEEmFaixa() {
        for (n in 0 until 5000) {
            val r = rnd(6_000 + n)
            val v = when (r.nextInt(4)) { 0 -> r.nextLong(); 1 -> r.nextInt(2_000_000_000).toLong(); 2 -> r.nextInt(2_000_000_000).toLong() * 1000; else -> Long.MAX_VALUE - r.nextInt(5) }
            val s = Xtream.segundosDeData(v)
            if (s != null) assertTrue("caso $n: $v -> $s", s in 1 until 95_617_584_000L)
            if (v in 1 until 95_617_584_000L) assertEquals("caso $n: segundos não mudam", v, s)
        }
    }

    // ------------------------------------------------------------------ canais ao vivo

    private fun canalSolto(r: Random, i: Int): JSONObject {
        val o = JSONObject()
        if (r.nextInt(8) != 0) o.put("stream_id", r.um<Any?>(i, "$i", i + 0.0, "", "null", JSONObject.NULL, true))
        if (r.nextInt(3) != 0) o.put("num", r.um<Any?>(i, "$i", 0, -1, 99_999, 100_000, 3, "3", "x", 2.5, JSONObject.NULL))
        if (r.nextInt(3) != 0) o.put("name", r.um("Globo", "", "  ", "A, B", "null", textoDificil(r, 0)))
        if (r.nextInt(3) != 0) o.put("stream_icon", r.um("http://l/x.png", "", "file:///x", "ftp://x", "http://a b", "javascript:1"))
        if (r.nextInt(3) != 0) o.put("category_id", r.um<Any?>(1, "1", "2", "9", JSONObject.NULL, 1.0))
        if (r.nextInt(3) != 0) o.put("epg_channel_id", r.um("globo.br", "", "null", "x".repeat(500)))
        if (r.nextInt(4) != 0) o.put("tv_archive", r.um<Any?>(1, "1", 0, "0", "x"))
        if (r.nextInt(4) != 0) o.put("tv_archive_duration", r.um<Any?>(3, "3", 0, -2, "x", 100_000))
        if (r.nextInt(4) != 0) o.put("added", r.um<Any?>("1700000000", 1700000000L, 0, -1, "x", Long.MAX_VALUE))
        if (r.nextInt(4) != 0) o.put("is_adult", r.um<Any?>(0, 1, "1", "0", true))
        return o
    }

    private val categorias = listOf(Xtream.Categoria("1", "Esportes"), Xtream.Categoria("2", "Filmes"))

    @Test fun listaDeCanaisNuncaQuebraENuncaRepeteNumero() {
        for (n in 0 until 2000) {
            val r = rnd(7_000 + n)
            val a = JSONArray()
            repeat(r.nextInt(30)) { i -> a.put(if (r.nextInt(10) == 0) r.um<Any?>(null, "x", 5, JSONArray()) else canalSolto(r, i)) }
            val canais = Xtream.lerCanais(a.toString(), conta, categorias, r.um("ts", "m3u8"))
            assertTrue(canais.size <= M3u.MAX_CANAIS)
            assertEquals("caso $n: número repetido em ${a}", canais.size, canais.map { it.numero }.toSet().size)
            for (c in canais) {
                assertTrue("caso $n: número ${c.numero}", c.numero >= 1)
                assertTrue("caso $n: nome vazio", c.nome.isNotEmpty())
                assertTrue("caso $n: url ${c.url}", M3u.urlAceita(c.url))
                assertTrue("caso $n: logo ${c.logo}", c.logo.isEmpty() || M3u.urlAceita(c.logo))
                assertTrue("caso $n: arquivoDias ${c.arquivoDias}", c.arquivoDias >= 0)
                assertTrue("caso $n: adicionado ${c.adicionado}", c.adicionado >= 0)
            }
        }
    }

    /** Dois canais com o mesmo stream_id (painel com defeito): o id do Canal serve de chave de favoritos e de guia. */
    @Test fun streamIdRepetidoNaoGeraDoisCanaisComOMesmoId() {
        val a = JSONArray()
        for (i in 1..3) a.put(JSONObject().put("stream_id", 7).put("name", "C$i").put("num", i))
        val ids = Xtream.lerCanais(a.toString(), conta).map { it.id }
        assertEquals("ids: $ids", ids.size, ids.toSet().size)
    }
}
