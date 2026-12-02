package br.paulo.tvlauncher

import br.paulo.tvlauncher.backup.Nuvem
import br.paulo.tvlauncher.backup.Nuvem.CodigoTv
import br.paulo.tvlauncher.backup.Nuvem.ItemComId
import br.paulo.tvlauncher.backup.Nuvem.Tokens
import br.paulo.tvlauncher.panel.PastaArquivos
import java.io.IOException
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Leitura tipada das nuvens (OneDrive pelo Graph, Dropbox, Box, Google Drive; NuvemModels, refatoração G, 02/12/2026): a
 * mesma saída do leitor antigo (JSONObject campo a campo, copiado aqui como [Antigo]) nas respostas de exemplo de
 * resources/nuvem (no formato das documentações, valores inventados) e nelas com cada campo usado trocado por um tipo
 * errado, apagado ou null. Erros também: mesmo tipo de exceção e, nas nossas (IOException), a mesma mensagem.
 * Diferença de propósito, testada à parte: null num campo de texto conta como ausente.
 */
class NuvemJsonTest {
    private fun recurso(n: String) = javaClass.getResource("/nuvem/$n")!!.readText()

    /** O leitor de antes (Nuvem.kt até 02/12/2026), sem mudar uma linha (o item() das pastas, só a parte que lê). */
    private object Antigo {
        private const val GRAPH = Nuvem.GRAPH
        private const val PASTA_GOOGLE = "application/vnd.google-apps.folder"

        fun lerFilhosGraph(json: String): Pair<List<PastaArquivos.Item>, String?> {
            val o = JSONObject(json)
            val a = o.optJSONArray("value")
            val itens = (0 until (a?.length() ?: 0)).mapNotNull { i ->
                val e = a!!.optJSONObject(i) ?: return@mapNotNull null
                PastaArquivos.Item(e.optString("name"), e.has("folder"), e.optLong("size"))
            }
            val prox = o.optString("@odata.nextLink").takeIf { it.startsWith("$GRAPH/") }
            return itens to prox
        }

        fun lerListaDropbox(json: String): Triple<List<PastaArquivos.Item>, String?, Boolean> {
            val o = JSONObject(json)
            val a = o.optJSONArray("entries")
            val itens = (0 until (a?.length() ?: 0)).mapNotNull { i ->
                val e = a!!.optJSONObject(i) ?: return@mapNotNull null
                when (e.optString(".tag")) {
                    "folder" -> PastaArquivos.Item(e.optString("name"), true, 0)
                    "file" -> PastaArquivos.Item(e.optString("name"), false, e.optLong("size"))
                    else -> null   // "deleted"
                }
            }
            return Triple(itens, o.optString("cursor").ifEmpty { null }, o.optBoolean("has_more"))
        }

        fun lerListaBox(json: String): Pair<List<ItemComId>, Int> {
            val o = JSONObject(json)
            val a = o.optJSONArray("entries")
            val itens = (0 until (a?.length() ?: 0)).mapNotNull { i ->
                val e = a!!.optJSONObject(i) ?: return@mapNotNull null
                val id = e.optString("id").takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                when (e.optString("type")) {
                    "folder" -> ItemComId(PastaArquivos.Item(e.optString("name"), true, 0), id)
                    "file" -> ItemComId(PastaArquivos.Item(e.optString("name"), false, e.optLong("size")), id)
                    else -> null
                }
            }
            return itens to o.optInt("total_count", itens.size)
        }

        fun lerListaDrive(json: String): Pair<List<ItemComId>, String?> {
            val o = JSONObject(json)
            val a = o.optJSONArray("files")
            val itens = (0 until (a?.length() ?: 0)).mapNotNull { i ->
                val e = a!!.optJSONObject(i) ?: return@mapNotNull null
                val id = e.optString("id").takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                val tipo = e.optString("mimeType")
                when {
                    tipo == PASTA_GOOGLE -> ItemComId(PastaArquivos.Item(e.optString("name"), true, 0), id)
                    tipo.startsWith("application/vnd.google-apps.") -> null
                    else -> ItemComId(PastaArquivos.Item(e.optString("name"), false, e.optString("size").toLongOrNull() ?: 0L), id)
                }
            }
            return itens to o.optString("nextPageToken").ifEmpty { null }
        }

        fun lerTokens(json: String): Tokens {
            val o = JSONObject(json)
            val acesso = o.optString("access_token")
            if (acesso.isEmpty()) throw IOException("NUVEM_" + o.optString("error", "sem_token"))
            return Tokens(acesso, o.optString("refresh_token").ifEmpty { null }, o.optLong("expires_in", 3600))
        }

        fun lerCodigoTv(json: String): CodigoTv {
            val o = JSONObject(json)
            val d = o.optString("device_code"); val u = o.optString("user_code")
            if (d.isEmpty() || u.isEmpty()) throw IOException("NUVEM_" + o.optString("error", "sem_codigo"))
            return CodigoTv(d, u, o.optString("verification_uri", Nuvem.MS_PAGINA), o.optInt("expires_in", 900), maxOf(2, o.optInt("interval", 5)))
        }

        fun arquivoGraph(json: String): Pair<Long, String> {
            val o = JSONObject(json)
            val link = o.optString("@microsoft.graph.downloadUrl")
            if (link.isEmpty()) throw IOException("BAD_NETWORK_NAME")
            return o.optLong("size") to link
        }

        fun arquivoDropbox(json: String): Pair<Long, String> {
            val o = JSONObject(json)
            val link = o.optString("link")
            if (link.isEmpty()) throw IOException("BAD_NETWORK_NAME")
            return (o.optJSONObject("metadata")?.optLong("size") ?: 0L) to link
        }
    }

    /** As classes de saída não têm equals: vira texto. Exceção: o tipo (e a mensagem, nas IOException nossas). */
    private fun txt(v: Any?): String = when (v) {
        is PastaArquivos.Item -> "Item(${v.nome},${v.pasta},${v.tamanho})"
        is ItemComId -> "${txt(v.item)}#${v.id}"
        is Tokens -> "Tokens(${v.acesso},${v.renovacao},${v.expiraEmS})"
        is CodigoTv -> "Codigo(${v.dispositivo},${v.usuario},${v.pagina},${v.expiraEmS},${v.intervaloS})"
        is Pair<*, *> -> "(${txt(v.first)}, ${txt(v.second)})"
        is Triple<*, *, *> -> "(${txt(v.first)}, ${txt(v.second)}, ${txt(v.third)})"
        is List<*> -> v.joinToString(prefix = "[", postfix = "]") { txt(it) }
        else -> v.toString()
    }

    private fun res(f: () -> Any?): String = runCatching(f).fold({ txt(it) }) { e ->
        if (e is IOException) "IOException ${e.message}" else e.javaClass.simpleName
    }

    private fun mesmaSaida(caso: String, json: String) {
        assertEquals(caso, res { Antigo.lerFilhosGraph(json) }, res { Nuvem.lerFilhosGraph(json) })
        assertEquals(caso, res { Antigo.lerListaDropbox(json) }, res { Nuvem.lerListaDropbox(json) })
        assertEquals(caso, res { Antigo.lerListaBox(json) }, res { Nuvem.lerListaBox(json) })
        assertEquals(caso, res { Antigo.lerListaDrive(json) }, res { Nuvem.lerListaDrive(json) })
        assertEquals(caso, res { Antigo.lerTokens(json) }, res { Nuvem.lerTokens(json) })
        assertEquals(caso, res { Antigo.lerCodigoTv(json) }, res { Nuvem.lerCodigoTv(json) })
        assertEquals(caso, res { Antigo.arquivoGraph(json) }, res { Nuvem.lerArquivoGraph(json) })
        assertEquals(caso, res { Antigo.arquivoDropbox(json) }, res { Nuvem.lerArquivoDropbox(json) })
    }

    private val arquivos = listOf("graph-children.json", "graph-item.json", "dropbox-list.json", "dropbox-link.json", "box-items.json",
        "drive-files.json", "token.json", "token-erro.json", "device-code.json")

    @Test fun respostasDeExemplo() {
        val (g, prox) = Nuvem.lerFilhosGraph(recurso("graph-children.json"))
        assertEquals("[Item(Filmes,true,0), Item(Viagem.mp4,false,1048576000), Item(Pasta vazia,true,0), Item(Grande.mkv,false,5368709120)]", txt(g))
        assertTrue(prox!!.startsWith(Nuvem.GRAPH))
        assertEquals(1048576000L to "https://public.ch.files.1drv.com/y4mExemplo/Viagem.mp4", Nuvem.lerArquivoGraph(recurso("graph-item.json")))
        assertEquals(3, Nuvem.lerListaDropbox(recurso("dropbox-list.json")).first.size)
        assertEquals(7212L, Nuvem.lerArquivoDropbox(recurso("dropbox-link.json")).first)
        assertEquals("[Item(Filmes,true,0)#12345, Item(Show.mp4,false,629644)#67890, Item(Id número.mkv,false,10)#777]", txt(Nuvem.lerListaBox(recurso("box-items.json")).first))
        assertEquals(listOf("1AbCdEf", "1Xyz", "1Num"), Nuvem.lerListaDrive(recurso("drive-files.json")).first.map { it.id })
        assertEquals("Tokens(EwBwA8l6Exemplo,M.C105_Exemplo,3599)", txt(Nuvem.lerTokens(recurso("token.json"))))
        assertEquals("IOException NUVEM_authorization_pending", res { Nuvem.lerTokens(recurso("token-erro.json")) })
        assertEquals("FQK5HW3UF", Nuvem.lerCodigoTv(recurso("device-code.json")).usuario)
        for (n in arquivos) mesmaSaida(n, recurso(n))
    }

    /** Valores do tipo errado; "sumir" apaga o campo (num item de lista, põe null). */
    private val tortos: List<Any> = listOf("", "  ", "x", "12", "0", "-3", "2.9", " 77 ", "true", "FALSE", "null", "folder", "file", "deleted",
        "web_link", "application/vnd.google-apps.folder", "application/vnd.google-apps.sheet", "video/mp4", "authorization_pending",
        "https://graph.microsoft.com/v1.0/me/next", "https://outro.site/x", 7, 0, -1, 2.9, 1e3, 1_487_889_741L, 5_368_709_120L, true, false,
        JSONObject().put("childCount", 1), JSONObject().put("size", 5), JSONArray().put(1).put("b"), JSONArray(), JSONObject(), "sumir")

    /** Campos de texto em que null é a diferença de propósito (fora da troca por null). */
    private val textos = setOf("name", ".tag", "type", "id", "mimeType", "@odata.nextLink", "cursor", "nextPageToken", "access_token",
        "refresh_token", "error", "device_code", "user_code", "verification_uri", "link", "@microsoft.graph.downloadUrl")

    /** Inteiro fora do Int só onde o leitor antigo lia Long (no código da TV, expires_in é Int) (o optInt dava a volta; o TolerantInt satura, de propósito). */
    private val soLong = setOf("size", "expires_in")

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

    // "a/b" separa os passos (as chaves do Graph têm ponto: "@odata.nextLink").
    private fun partes(c: String) = c.replace("[", "/").replace("]", "").split('/').filter { it.isNotEmpty() }

    @Test fun tortosDaoAMesmaSaida() {
        fun lista(campo: String, vararg f: String) = listOf(campo, "$campo[*]", "$campo[0]") + f.flatMap { listOf("$campo[*]/$it", "$campo[1]/$it") }
        val caminhos = mapOf(
            "graph-children.json" to lista("value", "name", "size", "folder") + listOf("@odata.nextLink", "*"),
            "graph-item.json" to listOf("@microsoft.graph.downloadUrl", "size", "*"),
            "dropbox-list.json" to lista("entries", ".tag", "name", "size") + listOf("cursor", "has_more", "*"),
            "dropbox-link.json" to listOf("link", "metadata", "metadata/size", "*"),
            "box-items.json" to lista("entries", "id", "type", "name", "size") + listOf("total_count", "*"),
            "drive-files.json" to lista("files", "id", "name", "mimeType", "size") + listOf("nextPageToken", "*"),
            "token.json" to listOf("access_token", "refresh_token", "expires_in", "error", "*"),
            "token-erro.json" to listOf("error", "access_token", "*"),
            "device-code.json" to listOf("device_code", "user_code", "verification_uri", "expires_in", "interval", "error", "*"))
        var n = 0
        for ((arq, cs) in caminhos) for (c in cs) {
            val p = partes(c)
            val ehTexto = p.last() in textos || p.last() == "*"   // "*" troca os textos também
            val vs = tortos.filter { !(it is Long && it > Int.MAX_VALUE && (p.last() !in soLong || arq == "device-code.json")) } +
                if (ehTexto) emptyList() else listOf<Any>(JSONObject.NULL)
            for (v in vs) {
                val o = JSONObject(recurso(arq)); trocar(o, p, v)
                mesmaSaida("$arq $c=$v", o.toString()); n++
            }
        }
        assertTrue("só $n variações", n > 2000)
        for (t in listOf("", "{", "[]", "null", "7", "\"x\"", "{}", """{"value":{}}""", """{"entries":[1,null,{}]}""", """{"files":"x"}""",
                """{"metadata":[],"link":"https://a/b"}""", """{"access_token":""}"""))
            mesmaSaida(t, t)
    }

    @Test fun nullDeTextoContaComoAusenteDePropósito() {
        // Antes (org.json do Android): o token de renovação "null" era guardado, o cursor "null" pedia a página seguinte e um
        // item do Box com id null virava o id "null".
        assertEquals(null, Nuvem.lerTokens("""{"access_token":"A","refresh_token":null}""").renovacao)
        assertEquals(null, Nuvem.lerListaDropbox("""{"entries":[],"cursor":null,"has_more":true}""").second)
        assertTrue(Nuvem.lerListaBox("""{"entries":[{"id":null,"type":"file","name":"x"}]}""").first.isEmpty())
        assertEquals("IOException NUVEM_sem_token", res { Nuvem.lerTokens("""{"error":null}""") })
        // E o link de download null virava o endereço "null" (o download falhava depois, sem dizer por quê).
        assertEquals("IOException BAD_NETWORK_NAME", res { Nuvem.lerArquivoGraph("""{"@microsoft.graph.downloadUrl":null,"size":5}""") })
    }
}
