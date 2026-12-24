package br.paulo.tvlauncher.cast

import java.io.InputStream
import java.net.URL
import java.security.SecureRandom

/**
 * Lógica pura do "repasse" que esconde usuário e senha de uma lista IPTV do Chromecast de destino.
 * Porquê: o endereço de um canal Xtream carrega usuário e senha (`/live/usuario/senha/id.m3u8`); o Chromecast busca o
 * endereço SOZINHO e grava a URL inteira no log dele, fora do nosso controle.
 * Para quê: "Transmitir" um canal ou filme de lista sem entregar a credencial ao aparelho de destino.
 * Como: [add] guarda o endereço real e devolve um caminho curto e temporário `/relay/<ficha>/<nome>`; o servidor da TV
 * busca o real e repassa o fluxo. Lista HLS (.m3u8) é reescrita: cada segmento e subvídeo vira uma ficha nova ([rewritePlaylist]),
 * então nem o conteúdo da lista mostra o endereço real. A ficha vence por ociosidade ([ttlMs]) e sai por uso (as mais antigas
 * saem primeiro, com lugar para cada lista inteira); o pedido nunca escolhe o destino: só fichas que nós mesmos cadastramos. Alvo local (loopback) é recusado.
 * Liga com: [CastFileServer] (os sockets), [CastCompat.isLocalHost] (recusa de alvo), CastFiles/CastToTv no :ui (decidem quando usar).
 */
class CastRelay(
    private val ttlMs: Long = 2 * 60 * 60_000L,
    private val clock: () -> Long = System::currentTimeMillis,
    private val random: SecureRandom = SecureRandom(),
    private val maxEntries: Int = 512,
) {
    class Target(val url: String, val userAgent: String?, val parent: String? = null) { internal var expiresAt: Long = 0 }

    /** Ordem de acesso: quem é lido de novo (lista de segmentos que o aparelho atualiza) fica; segmento lido uma vez sai primeiro. */
    private val tokens = LinkedHashMap<String, Target>(16, 0.75f, true)
    private val byUrl = HashMap<String, String>()

    /**
     * Quantos endereços cada lista HLS recente citou ([listSeen]). Uma lista de filme cita TODOS os segmentos de uma vez (2 h em
     * pedaços de 6 s = 1200) e o aparelho a lê uma vez só: com o teto fixo de [maxEntries] as fichas do começo do filme saíam
     * enquanto a própria lista era cadastrada, e o 1º segmento já respondia 404 (24/12/2026).
     */
    private val lists = object : LinkedHashMap<String, Int>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Int>?) = size > MAX_LISTS
    }
    /** Antes desta hora nenhuma ficha vence: a varredura de [purge] não precisa rodar a cada endereço de uma lista grande. */
    private var purgeAt = 0L

    /** De quanto em quanto tempo quem está repassando um fluxo longo deve chamar [find] de novo para a ficha não vencer no meio. */
    val renewEveryMs: Long get() = ttlMs / 8

    /** A lista [url] vai cadastrar [refs] endereços: abre lugar para ela inteira, além do teto normal. Chamar antes dos [add]. */
    @Synchronized fun listSeen(url: String, refs: Int) { lists[url] = refs }

    private fun limit() = minOf(maxEntries.toLong() + lists.values.sumOf { it.toLong() }, MAX_TOTAL.toLong()).toInt()

    /** Cadastra [url] e devolve `/relay/<ficha>/<nome>`; o mesmo endereço volta com a mesma ficha. */
    @Synchronized fun add(url: String, userAgent: String? = null, parent: String? = null): String {
        purge()
        val key = (userAgent ?: "") + "\n" + (parent ?: "") + "\n" + url
        byUrl[key]?.let { t -> tokens[t]?.let { it.expiresAt = clock() + ttlMs; return "/relay/$t/${nameOf(url)}" } }
        val limit = limit()
        while (tokens.size >= limit) removeOldest()
        val token = ByteArray(16).also(random::nextBytes).joinToString("") { "%02x".format(it) }
        tokens[token] = Target(url, userAgent, parent).also { it.expiresAt = clock() + ttlMs }
        byUrl[key] = token
        return "/relay/$token/${nameOf(url)}"
    }

    /**
     * O destino da ficha, ou null se não existe ou venceu. Renova o prazo dela e o das que vieram da mesma lista: quem está no
     * meio de um filme ainda vai pedir os segmentos do fim, cadastrados lá no começo (acima de 2 h eles venciam sem uso).
     */
    @Synchronized fun find(token: String): Target? {
        purge()
        val t = tokens[token] ?: return null
        val until = clock() + ttlMs
        t.expiresAt = until
        if (t.parent != null) tokens.values.forEach { if (it.parent == t.parent) it.expiresAt = until }
        return t
    }

    @Synchronized fun revokeAll() { tokens.clear(); byUrl.clear(); lists.clear() }
    @Synchronized fun count(): Int { purge(); return tokens.size }

    private fun removeOldest() {
        val first = tokens.entries.firstOrNull() ?: return
        tokens.remove(first.key)
        byUrl.values.remove(first.key)
    }

    private fun purge() {
        val now = clock()
        if (now < purgeAt) return
        val dead = tokens.filterValues { it.expiresAt <= now }.keys
        if (dead.isNotEmpty()) { tokens.keys.removeAll(dead); byUrl.values.removeAll(dead) }
        purgeAt = tokens.values.minOfOrNull { it.expiresAt } ?: (now + ttlMs)
    }

    /** O que a TV pergunta ao servidor de origem; o :ui liga isto ao `Http.call`. */
    interface Upstream {
        val code: Int
        /** O endereço que de fato respondeu (depois dos saltos): base dos endereços relativos da lista. */
        val url: String
        fun header(name: String): String?
        fun stream(): InputStream?
    }

    companion object {
        const val PREFIX = "/relay/"
        private const val MAX_PLAYLIST = 2 * 1024 * 1024
        /** Listas lembradas em [listSeen] (vídeo, áudio, legenda e as versões) e o teto de fichas somando todas. */
        private const val MAX_LISTS = 8
        private const val MAX_TOTAL = 20_000

        /** Quantos endereços a lista pode cadastrar (linhas de endereço e as com `URI="..."`), por cima. */
        fun refsIn(playlist: String): Int = playlist.lineSequence().count { it.isNotBlank() && (!it.startsWith("#") || "URI=\"" in it) }

        /**
         * Vale repassar? Só quando o endereço carrega credencial: usuário@ no endereço, parâmetro de senha/token, ou o
         * desenho do Xtream (`/live|movie|series/usuario/senha/id`, o programa que já passou `/timeshift/usuario/senha/minutos/inicio/id`
         * e a forma curta `/usuario/senha/id`). O resto vai direto:
         * repassar dobra o uso do Wi-Fi da TV (entra e sai o mesmo vídeo), então não se faz sem motivo.
         */
        fun needsRelay(url: String): Boolean {
            val l = url.trim().lowercase()
            if (!(l.startsWith("http://") || l.startsWith("https://"))) return false
            val auth = l.substringAfter("://").substringBefore('/').substringBefore('?')
            if ('@' in auth) return true
            val path = l.substringAfter("://").substringAfter('/', "").substringBefore('#').substringBefore('?')
            if (path.startsWith("cast/") || path.startsWith("relay/")) return false   // endereço nosso: já é curto e sem credencial
            val query = l.substringAfter('?', "").substringBefore('#')
            if (query.split('&').any { it.substringBefore('=') in CREDENTIAL_KEYS }) return true
            return XTREAM.containsMatchIn(path)
        }

        private val CREDENTIAL_KEYS = setOf("username", "password", "user", "pass", "pwd", "token", "key", "apikey", "api_key", "auth", "access_token", "sig", "signature")
        private val XTREAM = Regex("""^(?:(?:live|movie|series)/[^/]+/[^/]+/[^/]+|timeshift/[^/]+/[^/]+/.+|[^/]+/[^/]+/\d+(?:\.\w{1,5})?)$""")

        /** Só http/https e nunca o próprio aparelho: uma lista maliciosa não pode mandar a TV buscar o painel dela. */
        fun allowedTarget(url: String): Boolean {
            val l = url.trim().lowercase()
            return (l.startsWith("http://") || l.startsWith("https://")) && !CastCompat.isLocalHost(l)
        }

        /**
         * O mesmo, pelo ENDEREÇO IP que o nome do salto resolveu (Http.Redirects.Checked.acceptAddress): loopback, "este aparelho",
         * link-local e multicast nunca; rede de casa (10/8, 172.16/12, 192.168/16, fc00::/7, 100.64/10) só quando [from] já é de casa.
         */
        fun allowedAddress(from: String, to: java.net.InetAddress): Boolean {
            if (to.isLoopbackAddress || to.isAnyLocalAddress || to.isLinkLocalAddress || to.isMulticastAddress) return false
            val b = to.address
            val ula = b.size == 16 && (b[0].toInt() and 0xFE) == 0xFC
            val cgnat = b.size == 4 && (b[0].toInt() and 255) == 100 && (b[1].toInt() and 0xC0) == 64
            val privado = to.isSiteLocalAddress || ula || cgnat
            return !privado || CastCompat.isPrivateHost(from.trim().lowercase())
        }

        /**
         * Vale seguir de [from] (endereço que estamos buscando) para [to] (segmento da lista ou salto de redirecionamento)?
         * Regra (04/12/2026): [allowedTarget] sempre; e endereço de rede de casa só quando [from] já é de casa. O endereço que
         * o usuário cadastrou segue livre (Plex, IPTV local); uma lista pública não alcança roteador, câmera nem painel.
         */
        fun allowedHop(from: String, to: String): Boolean =
            allowedTarget(to) && (!CastCompat.isPrivateHost(to.trim().lowercase()) || CastCompat.isPrivateHost(from.trim().lowercase()))

        /** O nome que enfeita o endereço: o último pedaço do caminho (a extensão ajuda o receptor), só caracteres seguros. */
        fun nameOf(url: String): String {
            val last = url.substringBefore('#').substringBefore('?').substringAfterLast('/')
            return CastShare.safeName(last).takeLast(40).ifEmpty { "stream" }
        }

        /** É uma lista HLS? Pelo tipo que o servidor diz ou pela extensão do endereço que respondeu. */
        fun isPlaylist(contentType: String?, url: String): Boolean {
            val ct = contentType?.lowercase().orEmpty()
            if ("mpegurl" in ct || "m3u" in ct) return true
            val ext = url.substringBefore('#').substringBefore('?').substringAfterLast('.', "").lowercase()
            return ext == "m3u8" || ext == "m3u"
        }

        private val URI_ATTR = Regex("""URI="([^"]*)"""")

        /**
         * Reescreve a lista HLS: cada endereço (linha solta ou `URI="..."`) vira o que [register] devolve para o endereço
         * absoluto. Endereço que não pode ser repassado ([allowedTarget]) é tirado (linha vazia), nunca deixado como está.
         */
        fun rewritePlaylist(text: String, baseUrl: String, register: (String) -> String): String {
            fun mapped(ref: String): String? {
                val abs = runCatching { URL(URL(baseUrl), ref.trim()).toString() }.getOrNull() ?: return null
                return if (allowedHop(baseUrl, abs)) register(abs) else null
            }
            return text.lines().joinToString("\n") { raw ->
                val line = raw.trimEnd('\r')
                when {
                    line.isBlank() -> line
                    line.startsWith("#") -> URI_ATTR.replace(line) { m -> "URI=\"" + (mapped(m.groupValues[1]) ?: "") + "\"" }
                    else -> mapped(line) ?: ""
                }
            }
        }

        /** Lê no máximo 2 MB da lista; maior que isso não é lista que valha repassar (null). */
        fun readPlaylist(s: InputStream): String? {
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            while (true) {
                val n = s.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                if (out.size() > MAX_PLAYLIST) return null
            }
            return out.toString(Charsets.UTF_8.name())
        }
    }
}
