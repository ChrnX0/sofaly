package br.paulo.tvlauncher.player

import br.paulo.tvlauncher.Http
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.panel.Upnp
import java.io.InputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URLDecoder
import java.net.URLEncoder
import org.json.JSONObject
import kotlinx.serialization.json.JsonObject

/**
 * Jellyfin, etapa 3 das mídias da rede (07/11/2026). Servidor de mídia livre (GPL), comum em NAS de quem monta em casa.
 *
 *  1. [procurar]: o Jellyfin responde a um grito UDP na porta 7359 ("who is JellyfinServer?") com nome e endereço.
 *  2. [entrar]: login com usuário e senha; o servidor devolve um TOKEN. Guardamos o token (cifrado), nunca a senha.
 *  3. [listar]: bibliotecas (Filmes, Séries, Música...), pastas, temporadas e episódios; tudo pelo mesmo "ParentId".
 *  4. Tocar: o player recebe jellyfin://<id da conta>/<id do item> e só na hora de tocar vira o endereço com o token
 *     ([urlTocar]): o token não passa pelo Intent nem fica na lista de posições salvas.
 *
 * As partes de texto (JSON, cabeçalho) são puras e têm teste JVM (JellyfinTest).
 */
object Jellyfin {
    const val CONTINUAR = "*continuar"
    /** Ideia 29: "Adicionados há pouco" e busca no servidor ("*busca:" + o texto). */
    const val RECENTES = "*recentes"
    const val BUSCA = "*busca:"
    private const val PORTA_BUSCA = 7359
    private const val MAX_BYTES = 8 * 1024 * 1024

    /** Servidor achado na rede, ainda sem login. [emby] = é um Emby (mesma API; muda só o nome e a busca). */
    data class Achado(val nome: String, val endereco: String, val emby: Boolean = false)

    // ---------------------------------------------------------------- 1. procurar

    /** Jellyfin e Emby ao mesmo tempo (cada um responde ao seu grito). Se um endereço responder aos dois, fica Jellyfin. */
    fun procurarTodos(esperaMs: Int = 2500): List<Achado> {
        var emby: List<Achado> = emptyList()
        var jelly: List<Achado> = emptyList()
        Fundo.juntos(esperaMs + 1500L, { emby = procurar(esperaMs, true) }, { jelly = procurar(esperaMs, false) })
        return jelly + emby.filter { e -> jelly.none { it.endereco == e.endereco } }
    }

    fun procurar(esperaMs: Int = 2500, emby: Boolean = false): List<Achado> {
        val pedido = (if (emby) "who is EmbyServer?" else "who is JellyfinServer?").toByteArray()
        val achados = LinkedHashMap<String, Achado>()
        DatagramSocket().use { s ->
            s.broadcast = true
            s.soTimeout = 400
            s.send(DatagramPacket(pedido, pedido.size, InetAddress.getByName("255.255.255.255"), PORTA_BUSCA))
            val fim = System.currentTimeMillis() + esperaMs
            val buf = ByteArray(4096)
            while (System.currentTimeMillis() < fim) {
                val p = DatagramPacket(buf, buf.size)
                try { s.receive(p) } catch (_: SocketTimeoutException) { continue }
                val ip = p.address?.hostAddress ?: continue
                lerAchado(String(p.data, 0, p.length, Charsets.UTF_8), emby)?.let { doRemetente(it, ip) }?.let { achados[it.endereco] = it }
            }
        }
        return achados.values.toList()
    }

    fun lerAchado(texto: String, emby: Boolean = false): Achado? {
        val o = TmdbJson.top(texto, JellyfinDiscovery.serializer()) ?: return null
        val end = o.address.orEmpty().trimEnd('/')
        return if (!end.startsWith("http://") && !end.startsWith("https://")) null else Achado(o.name.orEmpty().ifEmpty { end }, end, emby)
    }

    /**
     * O achado só vale no aparelho que respondeu (caça r27, 03/12/2026). Antes valia o "Address" da resposta, qualquer
     * um: um aparelho da rede podia responder com o endereço de outro lugar (até na internet), e a pessoa digitava usuário
     * e senha para lá. Agora: Address no próprio IP de quem respondeu fica como veio; outro host vira http://<IP>:<porta>
     * (a porta do Address se for http com porta; senão a padrão 8096, a mesma do Jellyfin e do Emby). Só IPv4 da rede
     * (o grito é broadcast IPv4), como o Plex faz no GDM. Um nome (https://nas.lan:8920, o PublishedServerUrl) que
     * resolve para o próprio IP também fica como veio: servidor só com HTTPS não perde o login.
     */
    fun doRemetente(a: Achado, ip: String, resolver: (String) -> List<String> = ::ipsDe): Achado? {
        if (ip.isEmpty() || !ip.all { it.isDigit() || it == '.' } || !MidiaContas.servidorValido(ip)) return null
        val semEsquema = a.endereco.substringAfter("://")
        val fimAut = semEsquema.indexOfFirst { it == '/' || it == '?' || it == '#' || it == '\\' }
        val hostPorta = if (fimAut < 0) semEsquema else semEsquema.substring(0, fimAut)
        val limpa = (fimAut < 0 || semEsquema[fimAut] == '/') && '@' !in hostPorta &&
            '?' !in semEsquema && '#' !in semEsquema && '\\' !in semEsquema && a.endereco.none { it.isWhitespace() || it.code < 32 }
        if (limpa) {
            val host = hostPorta.substringBefore(':')
            if (host == ip) return a
            if (host.isNotEmpty() && !host.all { it.isDigit() || it == '.' } && ip in resolver(host)) return a
        }
        val porta = if ('@' !in hostPorta) hostPorta.substringAfter(':', "").toIntOrNull()?.takeIf { a.endereco.startsWith("http://") && it in 1..65535 } ?: 8096 else 8096
        val novo = "http://$ip:$porta"
        return a.copy(nome = if (a.nome == a.endereco) novo else a.nome, endereco = novo)
    }

    /** IPv4 de um nome (rede: só na busca, fora da thread da tela). Vazio se não resolve. */
    private fun ipsDe(host: String): List<String> =
        runCatching { java.net.InetAddress.getAllByName(host).mapNotNull { it.hostAddress } }.getOrDefault(emptyList())

    // ---------------------------------------------------------------- 2. entrar

    /** Cabeçalho que o Jellyfin exige em todo pedido: quem é o app (e o token, depois do login). */
    fun cabecalho(aparelho: String, token: String = ""): String =
        "MediaBrowser Client=\"Sofaly\", Device=\"Android TV\", DeviceId=\"$aparelho\", Version=\"1.0\"" +
            (if (token.isNotEmpty()) ", Token=\"$token\"" else "")

    /**
     * Faz o login e devolve a conta com token e id do usuário (sem a senha). [nome] null = perguntar ao servidor o nome
     * dele (/System/Info/Public, sem login); se nem isso vier, fica o endereço sem "http://". [tipo] = JELLYFIN ou EMBY.
     * Emby instalado atrás de proxy às vezes só responde em "/emby/...": se a raiz der 404, tenta com o prefixo.
     */
    fun entrar(servidor: String, usuario: String, senha: String, aparelho: String, nome: String?,
               tipo: String = ContaMidia.JELLYFIN): ContaMidia {
        val corpo = JSONObject().put("Username", usuario).put("Pw", senha).toString()
        var base = servidor
        val r = try {
            pedir("$base/Users/AuthenticateByName", cabecalho(aparelho), corpo)
        } catch (e: java.io.IOException) {
            if (tipo != ContaMidia.EMBY || e.message != "http 404" || base.endsWith("/emby")) throw e
            base = "$servidor/emby"
            pedir("$base/Users/AuthenticateByName", cabecalho(aparelho), corpo)
        }
        val (token, uid) = lerLogin(r)
        val nomeFinal = nome ?: runCatching { lerNomeServidor(pedir("$base/System/Info/Public", cabecalho(aparelho))) }.getOrNull()
            ?: servidor.substringAfter("://")
        return ContaMidia("", tipo, nomeFinal, base, usuario = usuario, token = token, usuarioId = uid)
    }

    /** O nome que o dono deu ao servidor ("ServerName"), ou null. */
    fun lerNomeServidor(texto: String): String? = TmdbJson.top(texto, JellyfinPublicInfo.serializer())?.serverName?.trim()?.ifEmpty { null }

    /** O token e o id do usuário do login; lança se a resposta não traz os dois (quem chama mostra o erro). */
    fun lerLogin(texto: String): Pair<String, String> {
        val o = TmdbJson.top(texto, JellyfinAuth.serializer())
        val token = o?.accessToken.orEmpty()
        val uid = o?.user?.id.orEmpty()
        require(token.isNotEmpty() && uid.isNotEmpty()) { "login sem token" }
        return token to uid
    }

    // ---------------------------------------------------------------- 3. listar

    /** Filhos de [pai]: "" = as bibliotecas (com "Continuar assistindo" na frente), CONTINUAR = os começados. */
    fun listar(c: ContaMidia, pai: String, aparelho: String): List<Upnp.Entrada> {
        val base = "${c.servidor}/Users/${c.usuarioId}"
        // Ideia 29: sinopse (Overview) e só a imagem principal (pôster), para a ficha ao lado da lista. Sem MediaSources
        // (caça r27): ninguém lia, e com as faixas de áudio e legenda de cada filme era o que estourava o teto da resposta.
        val campos = "Fields=Overview&EnableImageTypes=Primary&ImageTypeLimit=1"
        return when {
            pai == "" -> listOf(Upnp.Entrada(CONTINUAR, "Continuar assistindo", true, null, Upnp.Tipo.PASTA, null),
                Upnp.Entrada(RECENTES, "Adicionados há pouco", true, null, Upnp.Tipo.PASTA, null)) +
                lerItens(pedir("$base/Views", cabecalho(aparelho, c.token)), c)
            pai == CONTINUAR -> lerItens(pedir("$base/Items/Resume?Limit=40&$campos", cabecalho(aparelho, c.token)), c, comSerie = true)
            pai == RECENTES -> lerItens(pedir("$base/Items?SortBy=DateCreated&SortOrder=Descending&Recursive=true" +
                "&IncludeItemTypes=Movie,Episode,MusicAlbum&Limit=40&$campos", cabecalho(aparelho, c.token)), c, comSerie = true)
            pai.startsWith(BUSCA) -> lerItens(pedir("$base/Items?searchTerm=${enc(pai.removePrefix(BUSCA).take(100))}&Recursive=true" +
                "&IncludeItemTypes=Movie,Series,Episode,MusicAlbum,Audio&Limit=60&$campos", cabecalho(aparelho, c.token)), c, comSerie = true)
            // Pasta (biblioteca de milhares de filmes) em páginas: num pedido só passava do teto e a pasta inteira dava erro.
            else -> pastasPrimeiro(MediaPaging.collect({ "${it.id}|${it.url}" }) { inicio ->
                lerPagina(pedir("$base/Items?ParentId=${enc(pai)}&SortBy=SortName&SortOrder=Ascending" +
                    "&StartIndex=$inicio&Limit=${MediaPaging.PAGE}&$campos", cabecalho(aparelho, c.token)), c)
            })
        }
    }

    private fun pastasPrimeiro(l: List<Upnp.Entrada>) = l.filter { it.pasta } + l.filter { !it.pasta }

    /** Itens do JSON do Jellyfin viram entradas da lista. Pastas (biblioteca, série, temporada) primeiro. */
    fun lerItens(texto: String, c: ContaMidia, comSerie: Boolean = false): List<Upnp.Entrada> = lerPagina(texto, c, comSerie).items

    /** Como [lerItens], com quantos itens vieram e o total da pasta (TotalRecordCount), para pedir a próxima página. */
    fun lerPagina(texto: String, c: ContaMidia, comSerie: Boolean = false): MediaPaging.Page<Upnp.Entrada> {
        val raiz = TmdbJson.top(texto, JellyfinItems.serializer())
        val itens = raiz?.items ?: return MediaPaging.Page(emptyList(), 0, raiz?.total)
        val lista = itens.filterNotNull().mapNotNull { o ->
            val id = o.id.orEmpty().ifEmpty { return@mapNotNull null }
            val nome = nomeExibido(o, comSerie)
            // Pôster: caminho no servidor (sem o endereço nem o token; quem baixa junta os dois). Só id seguro.
            val capa = if ((o.imageTags as? JsonObject)?.containsKey("Primary") == true && id.all { it.isLetterOrDigit() || it == '-' })
                "/Items/$id/Images/Primary?maxHeight=450" else null
            val sinopse = o.overview.orEmpty().trim().take(700).ifEmpty { null }
            if (o.isFolder == true) Upnp.Entrada(id, nome, true, null, Upnp.Tipo.PASTA, capa, sinopse)
            else {
                val tipo = when (o.mediaType) {
                    "Video" -> Upnp.Tipo.VIDEO
                    "Audio" -> Upnp.Tipo.AUDIO
                    "Photo" -> Upnp.Tipo.FOTO
                    else -> Upnp.Tipo.OUTRO
                }
                val sufixo = if (tipo == Upnp.Tipo.AUDIO) "/audio" else ""
                Upnp.Entrada(id, nome, false, "jellyfin://${c.id}/$id$sufixo", tipo, capa, sinopse)
            }
        }
        return MediaPaging.Page(pastasPrimeiro(lista), itens.size, raiz.total)
    }

    /** "T2E5 · Nome do episódio" (com o nome da série na frente em "Continuar"); "Nome (2021)" para filme. */
    fun nomeExibido(o: JellyfinItem, comSerie: Boolean = false): String {
        val nome = o.name.orEmpty().ifEmpty { "?" }
        return when (o.type) {
            "Episode" -> {
                val t = o.season ?: -1; val e = o.index ?: -1
                val serie = o.seriesName.orEmpty()
                val marca = if (t >= 0 && e >= 0) "T${t}E$e · " else ""
                if (comSerie && serie.isNotEmpty()) "$serie · $marca$nome" else "$marca$nome"
            }
            "Movie" -> (o.year ?: 0).let { if (it > 0) "$nome ($it)" else nome }
            else -> nome
        }
    }

    // ---------------------------------------------------------------- 4. tocar

    /** jellyfin://<conta>/<item> -> o endereço do arquivo original (sem converter: o Chromecast toca quase tudo). */
    fun urlTocar(c: ContaMidia, item: String, audio: Boolean, fonte: String? = null): String =
        "${c.servidor}/${if (audio) "Audio" else "Videos"}/${enc(item)}/stream?static=true&api_key=${enc(c.token)}" +
            (if (fonte != null) "&MediaSourceId=${enc(fonte)}" else "")

    /** [fonte] = a versão escolhida do arquivo (MediaSourceId); null = a que o servidor escolher (VersoesArquivo). */
    data class Alvo(val conta: String, val item: String, val audio: Boolean, val fonte: String? = null)

    /** jellyfin://<conta>/<item>?s=<fonte>: o endereço de uma versão do arquivo. Fonte só com letras, números e "-". */
    fun uriFonte(conta: String, item: String, fonte: String) = "jellyfin://$conta/$item?s=${enc(fonte)}"

    /** As versões do arquivo de [item] (uma única, ou nenhuma, = lista vazia: toca direto). Pedido pequeno, só na hora de tocar. */
    fun versoes(c: ContaMidia, item: String, aparelho: String): List<VersoesArquivo.Versao> {
        if (item.isEmpty() || !item.all { it.isLetterOrDigit() || it == '-' }) return emptyList()
        val texto = pedir("${c.servidor}/Users/${c.usuarioId}/Items/${enc(item)}?Fields=MediaSources", cabecalho(aparelho, c.token))
        return lerVersoes(texto, c.id, item)
    }

    fun lerVersoes(texto: String, conta: String, item: String): List<VersoesArquivo.Versao> {
        val fontes = TmdbJson.top(texto, JellyfinSourcesItem.serializer())?.sources.orEmpty().filterNotNull()
        if (fontes.size < 2) return emptyList()
        val l = fontes.mapNotNull { f ->
            val id = f.id.orEmpty().takeIf { it.isNotEmpty() && it.all { ch -> ch.isLetterOrDigit() || ch == '-' } } ?: return@mapNotNull null
            val video = f.streams.orEmpty().filterNotNull().firstOrNull { it.type == "Video" }
            val rotulo = VersoesArquivo.rotulo(VersoesArquivo.resolucao(video?.height), video?.codec, f.container,
                VersoesArquivo.taxa(f.bitrate), VersoesArquivo.tamanho(f.size), f.name.orEmpty().ifEmpty { "?" })
            VersoesArquivo.Versao(rotulo, uriFonte(conta, item, id))
        }
        return if (VersoesArquivo.perguntar(l)) VersoesArquivo.distintas(l) else emptyList()
    }

    // ---------------------------------------------------------------- 5. contar ao servidor o que foi assistido

    /** Momentos que o player conta ao Jellyfin: começou, ainda tocando (a cada salvar) e parou. */
    enum class Momento(val caminho: String) { COMECOU("/Sessions/Playing"), TOCANDO("/Sessions/Playing/Progress"), PAROU("/Sessions/Playing/Stopped") }

    /**
     * Corpo do aviso. O Jellyfin conta o tempo em "ticks" (1 ms = 10 mil ticks). É com isso que ele monta o
     * "Continuar assistindo" e marca como visto quando a posição chega perto do fim.
     */
    fun corpoInforme(item: String, ms: Long, pausado: Boolean): String = JSONObject()
        .put("ItemId", item).put("PositionTicks", ms.coerceAtLeast(0) * 10_000).put("IsPaused", pausado)
        .put("PlayMethod", "DirectPlay").put("CanSeek", true).toString()

    /** Avisa o servidor. Falha de rede aqui não atrapalha o vídeo: quem chama ignora o erro. */
    fun informar(c: ContaMidia, aparelho: String, item: String, momento: Momento, ms: Long, pausado: Boolean = false) {
        pedir(c.servidor + momento.caminho, cabecalho(aparelho, c.token), corpoInforme(item, ms, pausado))
    }

    /** jellyfin://<conta>/<item>[/audio]. Id do item só com letras, números e "-" (o Jellyfin usa hexadecimal). */
    fun lerUri(uri: String): Alvo? {
        if (!uri.startsWith("jellyfin://")) return null
        val fonte = uri.substringAfter("?s=", "").takeIf { it.isNotEmpty() }?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrNull() ?: return null }
        if (fonte != null && !fonte.all { it.isLetterOrDigit() || it == '-' }) return null
        val partes = uri.substring(11).substringBefore('?').split('/')
        if (partes.size !in 2..3) return null
        val (conta, item) = partes
        val audio = partes.getOrNull(2) == "audio"
        if (partes.size == 3 && !audio) return null
        if (conta.isEmpty() || item.isEmpty() || !item.all { it.isLetterOrDigit() || it == '-' }) return null
        return Alvo(conta, item, audio, fonte)
    }

    // ---------------------------------------------------------------- HTTP

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    /**
     * Redirecionamento que pode ser seguido: só para o mesmo servidor (mesmo host; https nunca volta para http). O token
     * vai no X-Emby-Authorization, e o sistema só tira o "Authorization" num salto para outro host: seguir sozinho levaria
     * o token junto (caça r27, 03/12/2026; o Plex já não segue).
     */
    fun mesmoServidor(de: String, para: String): Boolean {
        val a = runCatching { java.net.URL(de) }.getOrNull() ?: return false
        val b = runCatching { java.net.URL(para) }.getOrNull() ?: return false
        if (b.protocol != "http" && b.protocol != "https") return false
        if (a.protocol == "https" && b.protocol != "https") return false
        val porta = { u: java.net.URL -> if (u.port == -1) u.defaultPort else u.port }
        return a.host.equals(b.host, ignoreCase = true) && (a.protocol != b.protocol || porta(a) == porta(b))
    }

    private fun pedir(url: String, auth: String, corpoJson: String? = null): String {
        // Http.call fecha a conexão também no 401/erro (antes um token vencido vazava uma por aviso de reprodução).
        return Http.call(Http.Request(url, method = if (corpoJson != null) "POST" else "GET",
            body = corpoJson?.toByteArray(Charsets.UTF_8), contentType = if (corpoJson != null) "application/json" else null,
            headers = mapOf(
                "Authorization" to auth,
                "X-Emby-Authorization" to auth,   // servidores antigos só leem este
                "Accept" to "application/json",
            ), connectMs = 6000, readMs = 20000, userAgent = null,
            redirects = Http.Redirects.Checked(3) { mesmoServidor(url, it) })) { r ->
            if (r.code == 401) throw SecurityException("401")
            if (r.code !in 200..299) throw java.io.IOException("http ${r.code}")
            if (r.code == 204) "" else r.stream()!!.use { limitado(it) }   // os avisos de reprodução respondem sem corpo
        }
    }

    private fun limitado(i: InputStream): String =
        (Http.readLimited(i, MAX_BYTES, cut = false) ?: throw IllegalArgumentException("resposta grande demais")).toString(Charsets.UTF_8)
}
