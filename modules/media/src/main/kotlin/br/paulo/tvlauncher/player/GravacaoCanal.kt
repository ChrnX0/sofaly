package br.paulo.tvlauncher.player

import br.paulo.tvlauncher.Http
import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Abre o canal para o gravador (14/11/2026): um fluxo de bytes MPEG-TS sem fim.
 *
 *  - Canal .ts (o normal do Xtream): o próprio GET HTTP, que nunca acaba.
 *  - Canal HLS (.m3u8): lê a lista, baixa os pedaços .ts em ordem e entrega emendados (TS emendado continua tocando).
 *    Lista "mestra" (várias qualidades): fica com a de maior qualidade. Pedaços fMP4 (raro em IPTV) não são aceitos.
 *    Pedaços cifrados com AES-128 (EXT-X-KEY, comum em listas M3U; o player os toca) são decifrados aqui com a chave que
 *    a própria lista dá: antes iam cifrados para o arquivo, e a gravação de horas não tocava (caça 24/12/2026).
 *  - Servidor que responde ao .m3u8 com MPEG-TS direto (o mesmo caso do FormatoAoVivo.tsDireto): é o fluxo do canal. Antes
 *    ele era lido inteiro como se fosse a lista, sem nunca acabar, até faltar memória no :player.
 *
 * TLS: a verificação padrão do Android, nunca desligada. Puro (sem Android), com teste JVM (GravacaoTest).
 */
object GravacaoCanal {
    private const val AGENTE = "TvLauncher-Player/1.0"   // o mesmo do player: a lista vê o mesmo "aparelho"
    private const val MAX_LISTA = 4 * 1024 * 1024   // uma lista ao vivo tem alguns KB; acima disto não é uma lista
    private const val CHAVE = 16                    // AES-128
    private const val SINCRONIA_TS = 0x47           // todo pacote MPEG-TS começa com este byte ("G"); uma lista, com "#"

    /** O servidor respondeu, mas não com 200. */
    class HttpRecusado(val codigo: Int) : IOException("HTTP $codigo")

    fun abrir(url: String, agente: String = ""): InputStream {
        val (c, final) = conectar(url, agente, leitura = 20_000)
        val tipo = c.contentType.orEmpty().lowercase()
        if (!ehHls(final, tipo)) return c.inputStream
        val e = BufferedInputStream(c.inputStream)
        e.mark(1)
        val primeiro = e.read()
        e.reset()
        if (primeiro == SINCRONIA_TS) return e
        return Hls(final, lerTexto(e), agente)
    }

    private fun lerTexto(e: InputStream): String =
        (e.use { Http.readLimited(it, MAX_LISTA, cut = false) } ?: throw IOException("lista HLS grande demais")).toString(Charsets.UTF_8)

    fun ehHls(url: String, tipo: String) = url.substringBefore('?').endsWith(".m3u8", ignoreCase = true) ||
        "mpegurl" in tipo

    private fun conectar(endereco: String, agente: String, leitura: Int): Pair<HttpURLConnection, String> {
        var url = endereco
        repeat(5) {
            if (!M3u.urlAceita(url)) throw IOException("endereço recusado")
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 10_000
            c.readTimeout = leitura
            c.instanceFollowRedirects = false
            c.setRequestProperty("User-Agent", agente.ifEmpty { AGENTE })
            val codigo = c.responseCode
            if (codigo in 300..399) {
                val destino = c.getHeaderField("Location"); c.disconnect()
                url = URL(URL(url), destino ?: throw IOException("redirecionamento sem destino")).toString()
                return@repeat
            }
            if (codigo != 200) { c.disconnect(); throw HttpRecusado(codigo) }
            return c to url
        }
        throw IOException("redirecionamentos demais")
    }

    private fun texto(url: String, agente: String): Pair<String, String> {
        val (c, final) = conectar(url, agente, leitura = 15_000)
        return lerTexto(c.inputStream) to final
    }

    // ---------------------------------------------------------------- HLS (lógica pura, testada)

    /** [chaves]: a chave de cada pedaço (null = em claro), na mesma ordem de [pedacos]. */
    class Lista(val sequencia: Long, val duracaoAlvoS: Int, val pedacos: List<String>, val fim: Boolean, val chaves: List<Chave?> = emptyList())

    /** AES-128 do HLS: onde pegar a chave e o vetor inicial ([iv] null = o número de sequência do pedaço, RFC 8216 5.2). */
    class Chave(val url: String, val iv: ByteArray?)

    /** A linha EXT-X-KEY: null = daqui em diante em claro. Outro método (SAMPLE-AES, DRM) não dá para gravar. */
    fun lerChave(base: String, linha: String): Chave? {
        val metodo = Regex("METHOD=([A-Z0-9-]+)", RegexOption.IGNORE_CASE).find(linha)?.groupValues?.get(1)?.uppercase()
        if (metodo == "NONE") return null
        val uri = Regex("URI=\"([^\"]+)\"", RegexOption.IGNORE_CASE).find(linha)?.groupValues?.get(1)
        if (metodo != "AES-128" || uri == null) throw IOException("HLS cifrado com $metodo não é gravado")
        val iv = Regex("IV=0x([0-9a-f]{1,32})", RegexOption.IGNORE_CASE).find(linha)?.groupValues?.get(1)?.padStart(32, '0')
        return Chave(resolver(base, uri), iv?.chunked(2)?.map { it.toInt(16).toByte() }?.toByteArray())
    }

    /** O pedaço [sequencia] em claro: AES-128-CBC com a chave de 16 bytes. */
    fun decifrar(entrada: InputStream, chave: ByteArray, iv: ByteArray?, sequencia: Long): InputStream {
        if (chave.size != CHAVE) throw IOException("chave do canal com ${chave.size} bytes")
        val vetor = iv ?: java.nio.ByteBuffer.allocate(16).putLong(8, sequencia).array()
        val c = Cipher.getInstance("AES/CBC/PKCS5Padding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(chave, "AES"), IvParameterSpec(vetor))
        return CipherInputStream(entrada, c)
    }

    /** Lista mestra: o endereço da variante de maior BANDWIDTH; null se não for mestra. */
    fun variante(base: String, texto: String): String? {
        var melhor: Pair<Long, String>? = null
        var banda = -1L
        for (l in texto.lineSequence().map { it.trim() }) {
            if (l.startsWith("#EXT-X-STREAM-INF", ignoreCase = true)) {
                banda = Regex("BANDWIDTH=(\\d+)", RegexOption.IGNORE_CASE).find(l)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
            } else if (banda >= 0 && l.isNotEmpty() && !l.startsWith("#")) {
                if (melhor == null || banda > melhor.first) melhor = banda to resolver(base, l)
                banda = -1
            }
        }
        return melhor?.second
    }

    fun lerLista(base: String, texto: String): Lista {
        var seq = 0L; var alvo = 6; var fim = false
        val pedacos = ArrayList<String>(); val chaves = ArrayList<Chave?>()
        var chave: Chave? = null   // vale para os pedaços seguintes, até a próxima EXT-X-KEY
        for (l in texto.lineSequence().map { it.trim() }) when {
            l.startsWith("#EXT-X-MEDIA-SEQUENCE:", true) -> seq = l.substringAfter(':').trim().toLongOrNull() ?: 0
            l.startsWith("#EXT-X-TARGETDURATION:", true) -> alvo = l.substringAfter(':').trim().toIntOrNull() ?: 6
            l.startsWith("#EXT-X-ENDLIST", true) -> fim = true
            l.startsWith("#EXT-X-MAP", true) -> throw IOException("HLS com fMP4 não é gravado")
            l.startsWith("#EXT-X-KEY:", true) -> chave = lerChave(base, l)
            l.isNotEmpty() && !l.startsWith("#") -> { pedacos += resolver(base, l); chaves += chave }
        }
        return Lista(seq, alvo.coerceIn(1, 30), pedacos, fim, chaves)
    }

    /** Os pedaços ainda não baixados: número de sequência > [ultimo]. Na primeira volta (ultimo < 0), só os 2 últimos. */
    fun novos(l: Lista, ultimo: Long): List<Pair<Long, String>> {
        val todos = l.pedacos.mapIndexed { i, u -> (l.sequencia + i) to u }
        return if (ultimo < 0) todos.takeLast(2) else todos.filter { it.first > ultimo }
    }

    fun resolver(base: String, rel: String): String = URL(URL(base), rel).toString()

    /** Fluxo que emenda os pedaços conforme a lista ao vivo cresce. */
    private class Hls(primeira: String, texto: String, private val agente: String) : InputStream() {
        private var endereco = variante(primeira, texto) ?: primeira
        private var lista: Lista? = if (endereco == primeira) lerLista(primeira, texto) else null
        private var ultimo = -1L
        private class Pedaco(val sequencia: Long, val url: String, val chave: Chave?)
        private val fila = ArrayDeque<Pedaco>()
        private var chaveLida: Pair<String, ByteArray>? = null   // a última: a mesma vale para muitos pedaços
        private var atual: InputStream? = null
        private var fechado = false

        private fun proximo(): InputStream? {
            var vazias = 0
            while (fila.isEmpty()) {
                if (fechado) return null
                val l = lista ?: texto(endereco, agente).let { (t, f) -> endereco = f; lerLista(f, t) }
                lista = null
                val n = novos(l, ultimo)
                n.forEach { (seq, url) -> fila.addLast(Pedaco(seq, url, l.chaves.getOrNull((seq - l.sequencia).toInt()))) }
                n.lastOrNull()?.let { ultimo = it.first }
                if (fila.isEmpty()) {
                    if (l.fim) return null
                    if (++vazias > 6) throw IOException("lista HLS parada")
                    Thread.sleep(l.duracaoAlvoS * 500L)
                }
            }
            val p = fila.removeFirst()
            val chave = p.chave?.let { bytesDaChave(it.url) }
            val e = conectar(p.url, agente, 20_000).first.inputStream
            return if (chave == null) e else decifrar(e, chave, p.chave.iv, p.sequencia)
        }

        private fun bytesDaChave(url: String): ByteArray {
            chaveLida?.let { if (it.first == url) return it.second }
            // O endereço vem da lista: uma resposta sem fim não pode encher a memória.
            val lida = conectar(url, agente, 15_000).first.inputStream.use { Http.readLimited(it, CHAVE, cut = false) }
            return (lida ?: throw IOException("chave do canal com mais de $CHAVE bytes")).also { chaveLida = url to it }
        }

        override fun read(): Int { val b = ByteArray(1); return if (read(b, 0, 1) <= 0) -1 else b[0].toInt() and 0xff }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            while (true) {
                val e = atual ?: proximo()?.also { atual = it } ?: return -1
                val n = e.read(b, off, len)
                if (n >= 0) return n
                runCatching { e.close() }; atual = null
            }
        }

        override fun close() { fechado = true; runCatching { atual?.close() }; atual = null }
    }
}
