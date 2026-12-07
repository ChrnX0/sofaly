package br.paulo.tvlauncher

import br.paulo.tvlauncher.panel.Upnp
import br.paulo.tvlauncher.player.ContaMidia
import br.paulo.tvlauncher.player.Jellyfin
import br.paulo.tvlauncher.player.MidiaContas
import br.paulo.tvlauncher.player.Plex
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Leitura tipada das listas do Jellyfin/Emby e do Plex (MediaServerModels, refatoração G, 02/12/2026): a mesma saída do
 * leitor antigo (JSONObject campo a campo, copiado aqui como [Antigo]) nas respostas de exemplo de resources/mediaserver
 * (no formato das respostas reais) e nelas com cada campo usado trocado por um tipo errado ou apagado. Diferença de
 * propósito, testada à parte: null num campo de texto é vazio (antes, o texto "null").
 */
class MediaServerJsonTest {
    private fun recurso(n: String) = javaClass.getResource("/mediaserver/$n")!!.readText()
    private val jelly = ContaMidia("c1", ContaMidia.JELLYFIN, "NAS", "http://nas:8096", token = "tok en", usuarioId = "u1")
    private val plex = ContaMidia("p1", ContaMidia.PLEX, "Sala", "http://192.168.1.5:32400", token = "TOK en", usuarioId = "abc123")

    /** Os leitores de antes, sem mudar uma linha (Jellyfin.kt e Plex.kt até 02/12/2026). */
    private object Antigo {
        fun jellyfinAchado(texto: String, emby: Boolean = false): Jellyfin.Achado? = runCatching {
            val o = JSONObject(texto)
            val end = o.optString("Address").trimEnd('/')
            if (!end.startsWith("http://") && !end.startsWith("https://")) null else Jellyfin.Achado(o.optString("Name").ifEmpty { end }, end, emby)
        }.getOrNull()

        fun jellyfinNome(texto: String): String? = runCatching { JSONObject(texto).optString("ServerName").trim().ifEmpty { null } }.getOrNull()

        fun jellyfinLogin(texto: String): Pair<String, String> {
            val o = JSONObject(texto)
            val token = o.optString("AccessToken")
            val uid = o.optJSONObject("User")?.optString("Id").orEmpty()
            require(token.isNotEmpty() && uid.isNotEmpty()) { "login sem token" }
            return token to uid
        }

        fun jellyItens(texto: String, c: ContaMidia, comSerie: Boolean = false): List<Upnp.Entrada> {
            val itens: JSONArray = runCatching { JSONObject(texto).optJSONArray("Items") }.getOrNull() ?: return emptyList()
            val lista = (0 until itens.length()).mapNotNull { i ->
                val o = itens.optJSONObject(i) ?: return@mapNotNull null
                val id = o.optString("Id").ifEmpty { return@mapNotNull null }
                val nome = jellyNome(o, comSerie)
                val capa = if (o.optJSONObject("ImageTags")?.has("Primary") == true && id.all { it.isLetterOrDigit() || it == '-' })
                    "/Items/$id/Images/Primary?maxHeight=450" else null
                val sinopse = o.optString("Overview").trim().take(700).ifEmpty { null }
                if (o.optBoolean("IsFolder")) Upnp.Entrada(id, nome, true, null, Upnp.Tipo.PASTA, capa, sinopse)
                else {
                    val tipo = when (o.optString("MediaType")) {
                        "Video" -> Upnp.Tipo.VIDEO
                        "Audio" -> Upnp.Tipo.AUDIO
                        "Photo" -> Upnp.Tipo.FOTO
                        else -> Upnp.Tipo.OUTRO
                    }
                    val sufixo = if (tipo == Upnp.Tipo.AUDIO) "/audio" else ""
                    Upnp.Entrada(id, nome, false, "jellyfin://${c.id}/$id$sufixo", tipo, capa, sinopse)
                }
            }
            return lista.filter { it.pasta } + lista.filter { !it.pasta }
        }

        fun jellyNome(o: JSONObject, comSerie: Boolean = false): String {
            val nome = o.optString("Name").ifEmpty { "?" }
            return when (o.optString("Type")) {
                "Episode" -> {
                    val t = o.optInt("ParentIndexNumber", -1); val e = o.optInt("IndexNumber", -1)
                    val serie = o.optString("SeriesName")
                    val marca = if (t >= 0 && e >= 0) "T${t}E$e · " else ""
                    if (comSerie && serie.isNotEmpty()) "$serie · $marca$nome" else "$marca$nome"
                }
                "Movie" -> o.optInt("ProductionYear", 0).let { if (it > 0) "$nome ($it)" else nome }
                else -> nome
            }
        }

        private fun idValido(s: String) = s.isNotEmpty() && s.length <= 64 && s.all { it.isLetterOrDigit() || it == '-' }

        fun plexServidores(texto: String): List<Plex.Servidor> {
            val a = runCatching { JSONArray(texto) }.getOrNull() ?: return emptyList()
            return (0 until a.length()).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                if (!o.optString("provides").split(',').contains("server")) return@mapNotNull null
                val token = o.optString("accessToken").takeIf { it.isNotBlank() && it != "null" } ?: return@mapNotNull null
                val id = o.optString("clientIdentifier").takeIf { idValido(it) } ?: return@mapNotNull null
                val cons = o.optJSONArray("connections") ?: JSONArray()
                val ends = ArrayList<Plex.Endereco>()
                for (j in 0 until cons.length()) {
                    val c = cons.optJSONObject(j) ?: continue
                    val local = c.optBoolean("local"); val relay = c.optBoolean("relay")
                    val uri = c.optString("uri").trimEnd('/')
                    if (uri.startsWith("https://") || uri.startsWith("http://")) ends += Plex.Endereco(uri, local, relay)
                    val ip = c.optString("address"); val porta = c.optInt("port", 0)
                    if (local && !relay && MidiaContas.servidorValido(ip) && porta in 1..65535) ends += Plex.Endereco("http://$ip:$porta", true, false)
                }
                val ordem = ends.distinctBy { it.uri }.sortedWith(compareBy({ it.relay }, { !it.local }, { !it.uri.startsWith("https") }))
                Plex.Servidor(o.optString("name").ifBlank { "Plex" }.take(60), id, token, ordem)
            }
        }

        fun plexBibliotecas(texto: String): List<Upnp.Entrada> {
            val dirs = runCatching { JSONObject(texto).optJSONObject("MediaContainer")?.optJSONArray("Directory") }.getOrNull() ?: return emptyList()
            return (0 until dirs.length()).mapNotNull { i ->
                val o = dirs.optJSONObject(i) ?: return@mapNotNull null
                val chave = o.optString("key").takeIf { k -> k.isNotEmpty() && k.all { it.isDigit() } } ?: return@mapNotNull null
                Upnp.Entrada("/library/sections/$chave/all", o.optString("title").ifBlank { "?" }, true, null, Upnp.Tipo.PASTA, null)
            }
        }

        fun plexItens(texto: String, c: ContaMidia, comSerie: Boolean = false): List<Upnp.Entrada> {
            val mc = runCatching { JSONObject(texto).optJSONObject("MediaContainer") }.getOrNull() ?: return emptyList()
            val itens = mc.optJSONArray("Metadata") ?: JSONArray()
            val lista = ArrayList<Upnp.Entrada>()
            for (i in 0 until itens.length()) {
                val o = itens.optJSONObject(i) ?: continue
                val nome = plexNome(o, comSerie)
                val parte = o.optJSONArray("Media")?.optJSONObject(0)?.optJSONArray("Part")?.optJSONObject(0)?.optString("key").orEmpty()
                val rk = o.optString("ratingKey").takeIf { k -> k.isNotEmpty() && k.all { it.isDigit() } }
                val capa = o.optString("thumb").takeIf { Plex.caminhoValido(it) }
                val sinopse = o.optString("summary").trim().take(700).ifEmpty { null }
                if (parte.isNotEmpty() && rk != null) {
                    if (!Plex.parteValida(parte)) continue
                    val tipo = when (o.optString("type")) {
                        "track" -> Upnp.Tipo.AUDIO
                        "photo" -> Upnp.Tipo.FOTO
                        else -> Upnp.Tipo.VIDEO
                    }
                    lista += Upnp.Entrada(rk, nome, false, Plex.uri(c.id, rk, parte), tipo, capa, sinopse)
                } else {
                    val chave = o.optString("key")
                    if (Plex.caminhoValido(chave)) lista += Upnp.Entrada(chave, nome, true, null, Upnp.Tipo.PASTA, capa, sinopse)
                }
            }
            val dirs = mc.optJSONArray("Directory") ?: JSONArray()
            for (i in 0 until dirs.length()) {
                val o = dirs.optJSONObject(i) ?: continue
                val chave = o.optString("key").let { k -> if (k.startsWith("/")) k else null } ?: continue
                if (Plex.caminhoValido(chave)) lista += Upnp.Entrada(chave, o.optString("title").ifBlank { "?" }, true, null, Upnp.Tipo.PASTA, null)
            }
            return lista.filter { it.pasta } + lista.filter { !it.pasta }
        }

        fun plexNome(o: JSONObject, comSerie: Boolean = false): String {
            val nome = o.optString("title").ifBlank { "?" }
            return when (o.optString("type")) {
                "episode" -> {
                    val t = o.optInt("parentIndex", -1); val e = o.optInt("index", -1)
                    val serie = o.optString("grandparentTitle")
                    val marca = if (t >= 0 && e >= 0) "T${t}E$e · " else ""
                    if (comSerie && serie.isNotEmpty()) "$serie · $marca$nome" else "$marca$nome"
                }
                "movie" -> o.optInt("year", 0).let { if (it > 0) "$nome ($it)" else nome }
                "season" -> if (comSerie && o.optString("parentTitle").isNotEmpty()) "${o.optString("parentTitle")} · $nome" else nome
                "track" -> o.optInt("index", 0).let { if (it > 0) "$it. $nome" else nome }
                else -> nome
            }
        }
    }

    // ---------------------------------------------------------------- respostas inteiras

    /** O conversor antigo não conhece "versões do arquivo" (recurso novo); o resto da saída tem de ser idêntico. */
    private fun semVersoes(l: List<Upnp.Entrada>) = l.map { it.copy(versoes = emptyList()) }

    @Test fun respostasDeExemplo() {
        val j = Jellyfin.lerItens(recurso("jellyfin-items.json"), jelly, comSerie = true)
        assertEquals(listOf("Season 1", "Movies", "Example Show · T1E1 · Pilot", "Example Movie (2021)", "Song", "Photo", "Book"), j.map { it.titulo })
        assertEquals("/Items/a1b2c3d4e5f60718293a4b5c6d7e8f90/Images/Primary?maxHeight=450", j[2].capa)
        assertEquals(null, j.last().capa)   // id com "/": sem pôster
        assertEquals("The first episode.", j[2].sinopse)
        val p = Plex.lerItens(recurso("plex-ondeck.json"), plex, comSerie = true)
        assertEquals(listOf("Example Show", "Example Show · Season 1", "Folder", "Example Show · T2E5 · Pilot", "Example Movie (2021)", "3. Song", "Photo"),
            p.map { it.titulo })
        assertEquals(2, p.first { it.id == "10" }.versoes.size)   // o filme do exemplo tem dois arquivos
        assertEquals(listOf("Movies", "TV Shows", "?"), Plex.lerBibliotecas(recurso("plex-sections.json")).map { it.titulo })
        val s = Plex.lerServidores(recurso("plex-resources.json"))
        assertEquals(listOf("Living Room Server", "Plex"), s.map { it.nome })
        assertEquals(listOf("https://192-0-2-10.0123456789abcdef.plex.direct:32400", "http://192.0.2.10:32400",
            "https://203-0-113-9.0123456789abcdef.plex.direct:32400", "https://198-51-100-4.0123456789abcdef.plex.direct:8443"), s[0].enderecos.map { it.uri })
        for (cs in listOf(false, true)) {
            assertEquals(Antigo.jellyItens(recurso("jellyfin-items.json"), jelly, cs), Jellyfin.lerItens(recurso("jellyfin-items.json"), jelly, cs))
            assertEquals(Antigo.plexItens(recurso("plex-ondeck.json"), plex, cs), semVersoes(Plex.lerItens(recurso("plex-ondeck.json"), plex, cs)))
        }
        assertEquals(Antigo.plexBibliotecas(recurso("plex-sections.json")), Plex.lerBibliotecas(recurso("plex-sections.json")))
        assertEquals(Antigo.plexServidores(recurso("plex-resources.json")), s)
    }

    // ---------------------------------------------------------------- cada campo torto

    /** Valores do tipo errado; "sumir" apaga o campo. */
    private val tortos: List<Any> = listOf("", "  ", "x", "12", "0", "-3", "2.9", "true", "FALSE", "Video", "Audio", "Episode", "Movie",
        "episode", "movie", "season", "track", "photo", "server", "client,server", "/library/metadata/9", "/library/parts/9/f.mkv",
        "http://192.0.2.5:1", "192.0.2.5", 7, 0, -1, 2.9, 1e3, 32400, 70000, true, false,
        JSONObject().put("Primary", "a"), JSONObject().put("a", 1), JSONArray().put(1).put("b"), JSONArray(), JSONObject(), "sumir")

    /** Campos de texto: o null deles é a diferença de propósito (fica fora daqui, no teste dela). */
    private val textos = setOf("Id", "Name", "Type", "MediaType", "Overview", "SeriesName", "title", "type", "key", "ratingKey", "thumb",
        "summary", "grandparentTitle", "parentTitle", "name", "provides", "accessToken", "clientIdentifier", "uri", "address", "Address",
        "ServerName", "AccessToken")

    private fun trocar(raiz: Any, caminho: List<String>, v: Any) {
        val passo = caminho.first(); val resto = caminho.drop(1)
        when (raiz) {
            is JSONObject -> {
                if (resto.isEmpty()) { if (v == "sumir") raiz.remove(passo) else raiz.put(passo, v); return }
                raiz.opt(passo)?.let { trocar(it, resto, v) }
            }
            is JSONArray -> {
                val idx = if (passo == "*") (0 until raiz.length()).toList() else listOf(passo.toInt())
                for (i in idx) {
                    if (i >= raiz.length()) continue
                    if (resto.isEmpty()) { if (v == "sumir") raiz.put(i, JSONObject.NULL) else raiz.put(i, v) } else trocar(raiz.get(i), resto, v)
                }
            }
        }
    }

    private fun partes(c: String) = c.replace("[", ".").replace("]", "").split('.').filter { it.isNotEmpty() }

    private fun variantes(json: String, caminhos: List<String>): Sequence<Pair<String, String>> = sequence {
        val lista = json.trimStart().startsWith("[")
        for (c in caminhos) {
            val campo = partes(c).last()
            for (v in tortos + if (campo in textos) emptyList() else listOf(JSONObject.NULL)) {
                val o: Any = if (lista) JSONArray(json) else JSONObject(json)
                trocar(o, partes(c), v)
                yield("$c=$v" to o.toString())
            }
        }
    }

    @Test fun jellyfinTortoDaAMesmaSaida() {
        val caminhos = listOf("Items", "Items[0]", "Items[*].Id", "Items[0].Id", "Items[*].Name", "Items[*].Type", "Items[0].Type",
            "Items[*].MediaType", "Items[*].IsFolder", "Items[1].IsFolder", "Items[*].Overview", "Items[*].SeriesName",
            "Items[*].ParentIndexNumber", "Items[*].IndexNumber", "Items[0].IndexNumber", "Items[*].ProductionYear", "Items[*].ImageTags",
            "Items[0].ImageTags", "Items[0].ImageTags.Primary")
        var n = 0
        for ((caso, json) in variantes(recurso("jellyfin-items.json"), caminhos)) {
            for (cs in listOf(false, true)) assertEquals("$caso comSerie=$cs", Antigo.jellyItens(json, jelly, cs), Jellyfin.lerItens(json, jelly, cs))
            n++
        }
        assertTrue(n > 600)
    }

    @Test fun plexTortoDaAMesmaSaida() {
        val itens = listOf("MediaContainer", "MediaContainer.Metadata", "MediaContainer.Metadata[0]", "MediaContainer.Metadata[*].title",
            "MediaContainer.Metadata[*].type", "MediaContainer.Metadata[0].type", "MediaContainer.Metadata[*].key", "MediaContainer.Metadata[*].ratingKey",
            "MediaContainer.Metadata[0].ratingKey", "MediaContainer.Metadata[*].thumb", "MediaContainer.Metadata[*].summary",
            "MediaContainer.Metadata[*].grandparentTitle", "MediaContainer.Metadata[*].parentTitle", "MediaContainer.Metadata[*].parentIndex",
            "MediaContainer.Metadata[*].index", "MediaContainer.Metadata[*].year", "MediaContainer.Metadata[*].Media",
            "MediaContainer.Metadata[1].Media[0]", "MediaContainer.Metadata[*].Media[0].Part", "MediaContainer.Metadata[0].Media[0].Part[0]",
            "MediaContainer.Metadata[*].Media[0].Part[0].key", "MediaContainer.Directory", "MediaContainer.Directory[0]",
            "MediaContainer.Directory[*].key", "MediaContainer.Directory[*].title")
        var n = 0
        for ((caso, json) in variantes(recurso("plex-ondeck.json"), itens)) {
            for (cs in listOf(false, true)) assertEquals("$caso comSerie=$cs", Antigo.plexItens(json, plex, cs), semVersoes(Plex.lerItens(json, plex, cs)))
            n++
        }
        val sec = listOf("MediaContainer", "MediaContainer.Directory", "MediaContainer.Directory[0]", "MediaContainer.Directory[*].key",
            "MediaContainer.Directory[*].title")
        for ((caso, json) in variantes(recurso("plex-sections.json"), sec)) { assertEquals(caso, Antigo.plexBibliotecas(json), Plex.lerBibliotecas(json)); n++ }
        val res = listOf("[0]", "[*].name", "[*].provides", "[0].provides", "[*].accessToken", "[*].clientIdentifier", "[*].connections",
            "[0].connections[0]", "[*].connections[*].uri", "[0].connections[1].uri", "[*].connections[*].address", "[*].connections[*].port",
            "[*].connections[*].local", "[0].connections[0].local", "[*].connections[*].relay", "[0].connections[2].relay")
        for ((caso, json) in variantes(recurso("plex-resources.json"), res)) { assertEquals(caso, Antigo.plexServidores(json), Plex.lerServidores(json)); n++ }
        assertTrue(n > 1500)
        for (t in listOf("", "{", "[]", "[1]", "null", "7", "\"x\"", "{}", """{"Items":{}}""", """{"MediaContainer":[]}""", """{"MediaContainer":{"Metadata":"x"}}""")) {
            assertEquals(t, Antigo.jellyItens(t, jelly), Jellyfin.lerItens(t, jelly))
            assertEquals(t, Antigo.plexItens(t, plex), semVersoes(Plex.lerItens(t, plex)))
            assertEquals(t, Antigo.plexBibliotecas(t), Plex.lerBibliotecas(t))
            assertEquals(t, Antigo.plexServidores(t), Plex.lerServidores(t))
        }
    }

    /** Entrar no Jellyfin/Emby: busca na rede, nome do servidor e login (o login lança quando falta token ou id). */
    private fun mesmoLogin(caso: String, json: String) {
        for (emby in listOf(false, true)) assertEquals(caso, Antigo.jellyfinAchado(json, emby), Jellyfin.lerAchado(json, emby))
        assertEquals(caso, Antigo.jellyfinNome(json), Jellyfin.lerNomeServidor(json))
        assertEquals(caso, runCatching { Antigo.jellyfinLogin(json) }.getOrNull(), runCatching { Jellyfin.lerLogin(json) }.getOrNull())
    }

    @Test fun jellyfinEntrarDaAMesmaSaida() {
        val achado = """{"Address":"http://192.0.2.7:8096/","Id":"0f3a","Name":"Servidor de exemplo","EndpointAddress":null}"""
        val info = """{"LocalAddress":"http://192.0.2.7:8096","ServerName":" Casa ","Version":"10.11.0","ProductName":"Jellyfin Server","Id":"0f3a"}"""
        val login = """{"User":{"Name":"exemplo","ServerId":"0f3a","Id":"u42","HasPassword":true},"SessionInfo":{"Id":"s1"},"AccessToken":"tok123","ServerId":"0f3a"}"""
        assertEquals(Jellyfin.Achado("Servidor de exemplo", "http://192.0.2.7:8096", false), Jellyfin.lerAchado(achado))
        assertEquals("Casa", Jellyfin.lerNomeServidor(info)); assertEquals("tok123" to "u42", Jellyfin.lerLogin(login))
        var n = 0
        for ((json, caminhos) in listOf(achado to listOf("Address", "Name"), info to listOf("ServerName"), login to listOf("AccessToken", "User", "User.Id")))
            for ((caso, v) in variantes(json, caminhos)) { mesmoLogin(caso, v); n++ }
        assertTrue("só $n variações", n > 200)
        for (t in listOf("", "{", "[]", "null", "7", "{}", """{"User":[]}""", """{"User":"u","AccessToken":"t"}""")) mesmoLogin(t, t)
        // Diferença de propósito: null no nome, endereço ou token conta como ausente (antes "null" virava nome ou token).
        assertEquals("http://192.0.2.7:8096", Jellyfin.lerAchado("""{"Address":"http://192.0.2.7:8096","Name":null}""")!!.nome)
        assertEquals(null, Jellyfin.lerNomeServidor("""{"ServerName":null}"""))
        assertTrue(runCatching { Jellyfin.lerLogin("""{"AccessToken":null,"User":{"Id":"u"}}""") }.isFailure)
    }

    @Test fun nullDeTextoViraVazioDePropósito() {
        // Antes: Id null virava o item "null"; Name/Overview/SeriesName null viravam o texto "null" na tela.
        val j = Jellyfin.lerItens("""{"Items":[{"Id":null,"Name":"x"},{"Id":"a1","Name":null,"Overview":null,"Type":"Episode",
            "SeriesName":null,"ParentIndexNumber":1,"IndexNumber":2}]}""", jelly, comSerie = true)
        assertEquals(listOf(Upnp.Entrada("a1", "T1E2 · ?", false, "jellyfin://c1/a1", Upnp.Tipo.OUTRO, null, null)), j)
        // Plex: título null = "?", série null não entra no nome; servidor com nome null = "Plex", endereço null não vira "http://null".
        val p = Plex.lerItens("""{"MediaContainer":{"Metadata":[{"key":"/library/metadata/1","type":"season","title":null,"parentTitle":null,"summary":null}]}}""",
            plex, comSerie = true)
        assertEquals(listOf(Upnp.Entrada("/library/metadata/1", "?", true, null, Upnp.Tipo.PASTA, null, null)), p)
        val s = Plex.lerServidores("""[{"name":null,"provides":"server","accessToken":"T","clientIdentifier":"s1",
            "connections":[{"address":null,"port":32400,"local":true,"relay":false}]}]""")
        assertEquals(listOf(Plex.Servidor("Plex", "s1", "T", emptyList())), s)
    }
}
