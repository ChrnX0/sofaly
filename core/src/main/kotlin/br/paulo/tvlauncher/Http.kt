package br.paulo.tvlauncher

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * O GET de texto que o app inteiro usa (refatoração de 21/11/2026). Antes havia uma cópia em cada arquivo (AvisoChuva,
 * AvisoTemperatura, ClimaFontes, Previsão, Rádios, Podcasts...), com tempos, limites e User-Agent diferentes por acaso.
 *
 * Regras de todos os pedidos:
 * - [USER_AGENT] único e identificável (o MET Norway exige um agente com contato; os outros só agradecem).
 * - Teto de bytes: uma resposta que não acaba (um link que é o próprio áudio, um servidor quebrado) não enche a memória.
 *   [cut] = true corta no teto e segue com o que leu; false devolve null quando passa do teto.
 * - Só 200 vale. Outro código devolve null; erro de rede vira IOException, para quem chama decidir (ver [getTextOrNull]).
 * Cabeçalhos de API, POST, PUT e redirecionamento conferido salto a salto passam por [call] (cliente HTTP único da
 * refatoração G, 02/12/2026): cada um diz no [Request] as regras dele (destino aceito, teto, tempos), sem copiar o laço.
 */
object Http {
    /** O nome do app para os servidores. Agentes exigidos por um serviço (OpenSubtitles, Trakt, listas IPTV) ficam lá. */
    const val USER_AGENT = "Sofaly/1.0 (+https://sofaly.tv)"
    const val MAX_BYTES = 4_000_000

    /**
     * GET de [url] e o corpo como texto UTF-8, ou null se a resposta não for 200 ou passar de [maxBytes] sem [cut].
     * [followRedirects] = false quando o destino foi conferido antes (um 302 levaria para outro host, ex.: 127.0.0.1).
     */
    @Throws(IOException::class)
    fun getText(
        url: String,
        connectMs: Int = 8_000,
        readMs: Int = 8_000,
        maxBytes: Int = MAX_BYTES,
        cut: Boolean = false,
        followRedirects: Boolean = true,
        userAgent: String = USER_AGENT,
        headers: Map<String, String> = emptyMap(),
    ): String? = call(Request(url, headers = headers, connectMs = connectMs, readMs = readMs, userAgent = userAgent,
        redirects = if (followRedirects) Redirects.Follow else Redirects.None)) { r ->
        if (r.code != 200) null else r.text(maxBytes, cut)
    }

    /** O mesmo [getText], mas erro de rede também vira null (para quem só quer "tem ou não tem"). */
    fun getTextOrNull(
        url: String,
        connectMs: Int = 8_000,
        readMs: Int = 8_000,
        maxBytes: Int = MAX_BYTES,
        cut: Boolean = false,
        followRedirects: Boolean = true,
    ): String? = try { getText(url, connectMs, readMs, maxBytes, cut, followRedirects) } catch (e: IOException) { null }

    /**
     * GET (sem [body]) ou POST JSON numa outra TV ou serviço nosso: devolve o código HTTP e até [maxBytes] do corpo
     * (cortado), também de uma resposta de erro. Erro de rede vira IOException. Antes, EntreTvs e MudarDeTv tinham
     * cada um a sua cópia, que lia o corpo inteiro na memória antes de cortar (enxugamento da G, 01/12/2026).
     */
    @Throws(IOException::class)
    fun exchange(
        url: String,
        body: String?,
        connectMs: Int,
        readMs: Int,
        headers: Map<String, String> = emptyMap(),
        maxBytes: Int = 64 * 1024,
    ): Pair<Int, String?> = call(Request(url, method = if (body != null) "POST" else "GET", body = body?.toByteArray(),
        contentType = if (body != null) "application/json; charset=utf-8" else null,
        // Como antes: os cabeçalhos extras só valem no POST (o GET entre TVs não leva token).
        headers = mapOf("Accept" to "application/json") + (if (body != null) headers else emptyMap()),
        connectMs = connectMs, readMs = readMs, userAgent = null, redirects = Redirects.None, useCaches = false, fixedLength = true)) { r ->
        r.code to r.bytes(maxBytes, cut = true)?.toString(Charsets.UTF_8)
    }

    /** Como seguir um 3xx (304 não é redirecionamento: volta para quem chamou). */
    sealed class Redirects {
        /** O HttpURLConnection segue sozinho (só dentro do mesmo protocolo). */
        object Follow : Redirects()
        /** O 3xx volta para quem chamou (destino já conferido antes: um 302 levaria a outro host, ex.: 127.0.0.1). */
        object None : Redirects()
        /**
         * Segue à mão até [hops] saltos, e cada destino (absoluto) passa por [accept] antes de ser pedido; recusado vira
         * [RedirectRefused]. Mais saltos que [hops] vira IOException. Era o laço copiado em PlayerLogos, WallpaperLink etc.
         */
        class Checked(val hops: Int, val accept: (String) -> Boolean) : Redirects() {
            /**
             * Confere o ENDEREÇO IP de cada salto http (não o nome): [from] é o endereço do salto anterior. O nome é resolvido
             * uma vez aqui e a conexão vai direto a esse IP (com o cabeçalho Host), então um nome público que passa a
             * apontar para 192.168.x (nip.io, DNS do atacante, rebinding) não chega ao roteador. Em https o certificado já
             * barra (o aparelho da rede de casa não tem certificado do nome), então só o http é fixado. null = não confere.
             * Fica fora do construtor para quem já escreve `Checked(n) { ... }` não passar a ter o lambda trocado de lugar.
             */
            var acceptAddress: ((from: String, addr: java.net.InetAddress) -> Boolean)? = null
                private set

            fun comEndereco(guarda: (from: String, addr: java.net.InetAddress) -> Boolean): Checked = apply { acceptAddress = guarda }

            /**
             * O endereço de onde veio o PRIMEIRO pedido (a lista HLS que citou este segmento). Com ele, o primeiro pedido também
             * passa por [acceptAddress], como um salto: o endereço que um servidor de fora escreveu numa lista não é o que a
             * pessoa cadastrou. null (o padrão) = o primeiro pedido segue livre.
             */
            var origem: String? = null
                private set

            fun comOrigem(de: String?): Checked = apply { origem = de }
        }
    }

    class RedirectRefused(val target: String) : IOException("redirecionamento recusado")

    /**
     * Um pedido. [userAgent] null = sem User-Agent nosso (o do sistema). [signRelay] = assina com [RelaySign] (rotas abertas
     * do api.sofaly.tv), sobre o método, o caminho e o [body] deste pedido.
     */
    class Request(
        val url: String,
        val method: String = "GET",
        val body: ByteArray? = null,
        val contentType: String? = null,
        val headers: Map<String, String> = emptyMap(),
        val connectMs: Int = 8_000,
        val readMs: Int = 8_000,
        val userAgent: String? = USER_AGENT,
        val redirects: Redirects = Redirects.Follow,
        val useCaches: Boolean = true,
        val signRelay: Boolean = false,
        /**
         * true = corpo em modo de tamanho fixo (setFixedLengthStreamingMode: não guarda cópia, mas um POST que cai numa
         * conexão reaproveitada morta não é repetido). false = o sistema guarda o corpo e repete sozinho nesse caso;
         * era o padrão de quem não chamava setFixedLengthStreamingMode, e continua sendo.
         */
        val fixedLength: Boolean = false,
    )

    /** A resposta, válida só dentro do bloco de [call] (a conexão fecha na saída). */
    class Response internal constructor(private val c: HttpURLConnection) {
        val code: Int = c.responseCode
        /** O endereço que respondeu (depois dos saltos). */
        val url: String get() = c.url.toString()
        val contentLength: Long get() = c.contentLengthLong
        fun header(name: String): String? = c.getHeaderField(name)
        fun headerDate(name: String, default: Long): Long = c.getHeaderFieldDate(name, default)
        /** O corpo: de 2xx pelo inputStream, de outro código pelo errorStream (pode ser null). */
        fun stream(): InputStream? = if (code in 200..299) c.inputStream else c.errorStream
        /** Até [max] bytes do corpo ([readLimited]); null sem corpo ou, sem [cut], acima do teto. */
        fun bytes(max: Int = MAX_BYTES, cut: Boolean = false): ByteArray? = stream()?.use { readLimited(it, max, cut) }
        fun text(max: Int = MAX_BYTES, cut: Boolean = false): String? = bytes(max, cut)?.toString(Charsets.UTF_8)
    }

    /**
     * Faz o pedido e entrega a resposta a [use]; a conexão sempre fecha na saída. Erro de rede vira IOException (quem chama
     * decide). É o cliente HTTP único da refatoração G: quem ainda abre a própria conexão migra para cá aos lotes;
     * fluxos sem fim (rádio, gravação) ficam de fora até haver um jeito de cancelar de outra thread.
     */
    @Throws(IOException::class)
    fun <T> call(req: Request, use: (Response) -> T): T {
        val host = runCatching { URL(req.url).host }.getOrNull()
        var code = 0   // guarda o código para a lição: 5xx sem parar também é site falhando
        val r = try { callOnce(req) { code = it.code; use(it) } } catch (e: RedirectRefused) { throw e } catch (e: IOException) {
            br.paulo.tvlauncher.observer.HttpFailures.failed(host); throw e   // lição da Sofy: falha repetida (#1003)
        }
        if (code >= 500) br.paulo.tvlauncher.observer.HttpFailures.failed(host) else br.paulo.tvlauncher.observer.HttpFailures.ok(host)
        return r
    }

    private fun <T> callOnce(req: Request, use: (Response) -> T): T {
        var url = req.url
        val conferido = req.redirects as? Redirects.Checked
        var anterior = conferido?.origem ?: req.url
        var saltos = 0
        while (true) {
            val guarda = (req.redirects as? Redirects.Checked)?.acceptAddress
            // Só os saltos (o endereço que a pessoa cadastrou, o 1º, segue livre, salvo se veio de uma lista: Checked.origem)
            // e só em http (ver Redirects.Checked).
            val fixado = if (guarda != null && (saltos > 0 || conferido?.origem != null) && url.startsWith("http://", ignoreCase = true)) fixarEndereco(url, anterior, guarda) else null
            val c = (fixado?.first ?: URL(url)).openConnection() as HttpURLConnection
            try {
                fixado?.second?.let { c.setRequestProperty("Host", it) }
                c.connectTimeout = req.connectMs; c.readTimeout = req.readMs
                c.instanceFollowRedirects = req.redirects === Redirects.Follow
                if (!req.useCaches) c.useCaches = false
                if (req.method != "GET") c.requestMethod = req.method
                req.userAgent?.let { c.setRequestProperty("User-Agent", it) }
                for ((k, v) in req.headers) c.setRequestProperty(k, v)
                req.contentType?.let { c.setRequestProperty("Content-Type", it) }
                if (req.signRelay) for ((k, v) in RelaySign.headers(req.method, c.url.path, req.body ?: ByteArray(0))) c.setRequestProperty(k, v)
                if (req.body != null) {
                    c.doOutput = true
                    if (req.fixedLength) c.setFixedLengthStreamingMode(req.body.size)
                    c.outputStream.use { it.write(req.body) }
                }
                val code = c.responseCode
                val checked = req.redirects as? Redirects.Checked
                if (checked != null && code in 300..399 && code != 304) {
                    val destino = c.getHeaderField("Location")
                    if (destino != null) {
                        if (++saltos > checked.hops) throw IOException("redirecionamentos demais")
                        val prox = URL(URL(url), destino).toString()
                        if (!checked.accept(prox)) throw RedirectRefused(prox)
                        anterior = url
                        url = prox
                        continue
                    }
                }
                return use(Response(c))
            } finally { c.disconnect() }
        }
    }

    /**
     * Resolve o nome de [url] uma vez, confere cada endereço com [guarda] e devolve a URL com o IP no lugar do nome mais o
     * cabeçalho Host original. Sem endereço aceito: [RedirectRefused]. Sem userinfo na URL nova (um salto não leva senha).
     * Público para o teste (HttpTest): a resolução é trocável por [resolver].
     */
    fun fixarEndereco(
        url: String, de: String, guarda: (String, java.net.InetAddress) -> Boolean,
        resolver: (String) -> List<java.net.InetAddress> = { java.net.InetAddress.getAllByName(it).toList() },
    ): Pair<URL, String> {
        val u = URL(url)
        val enderecos = try { resolver(u.host) } catch (e: java.net.UnknownHostException) { throw IOException("nome não resolvido") }
        if (enderecos.isEmpty() || !enderecos.all { guarda(de, it) }) throw RedirectRefused(url)   // um endereço ruim entre os bons recusa tudo
        val ip = (enderecos.firstOrNull { it is java.net.Inet4Address } ?: enderecos.first()).hostAddress ?: throw RedirectRefused(url)   // IPv4 primeiro: é o que a rede de casa fala
        val literal = if (ip.contains(':')) "[${ip.substringBefore('%')}]" else ip
        val host = if (u.port != -1) "${u.host}:${u.port}" else u.host
        return URL("http", literal, u.port, u.file) to host
    }

    /** Lê até [max] bytes. Passou do teto: corta ([cut]) ou devolve null. Puro (HttpTest). */
    fun readLimited(input: InputStream, max: Int, cut: Boolean): ByteArray? {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(buf, 0, minOf(buf.size, max + 1 - out.size()))
            if (n < 0) break
            out.write(buf, 0, n)
            if (out.size() > max) return if (cut) out.toByteArray().copyOf(max) else null
        }
        return out.toByteArray()
    }
}
