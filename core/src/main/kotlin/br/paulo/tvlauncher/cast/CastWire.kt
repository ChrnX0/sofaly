package br.paulo.tvlauncher.cast

import java.io.ByteArrayOutputStream
import java.io.InputStream

/**
 * Mensagem do protocolo Cast v2 (cast_channel.proto), codificada à mão.
 * Porquê: falar com Chromecast/TV com Cast sem o SDK do Google (que exige Google Play services e engorda o app).
 * Para quê: "Enviar para outra TV" funciona também em TV sem Google e não traz dependência nova.
 * Como: só os campos usados (1 a 6, texto); o quadro no fio é 4 bytes (big-endian) de tamanho + protobuf.
 * Liga com: [CastProtocol] (monta o texto), [CastSession] (decide o que mandar) e a conexão TLS da porta 8009
 * (fica na parte com tela/rede, fora deste arquivo).
 */
data class CastMessage(
    val source: String,
    val destination: String,
    val namespace: String,
    val payload: String,
    /** Corpo binário (payload_type BINARY, campo 7): só o canal deviceauth usa. null = mensagem de texto. */
    val binary: ByteArray? = null,
) {
    override fun equals(other: Any?) = other is CastMessage && source == other.source && destination == other.destination &&
        namespace == other.namespace && payload == other.payload && (binary?.contentEquals(other.binary) ?: (other.binary == null))
    override fun hashCode() = listOf(source, destination, namespace, payload, binary?.contentHashCode()).hashCode()
}

object CastWire {
    /** Teto de um quadro: evita alocar 4 GB por causa de 4 bytes ruins vindos da rede. */
    const val MAX_FRAME = 64 * 1024

    fun encode(m: CastMessage): ByteArray {
        val out = ByteArrayOutputStream()
        varintField(out, 1, 0)                 // protocol_version = CASTV2_1_0
        stringField(out, 2, m.source)
        stringField(out, 3, m.destination)
        stringField(out, 4, m.namespace)
        if (m.binary != null) {
            varintField(out, 5, 1)             // payload_type = BINARY
            bytesField(out, 7, m.binary)
        } else {
            varintField(out, 5, 0)             // payload_type = STRING
            stringField(out, 6, m.payload)
        }
        return out.toByteArray()
    }

    /** Protobuf já com o prefixo de 4 bytes do tamanho, pronto para o socket. */
    fun frame(m: CastMessage): ByteArray {
        val body = encode(m)
        require(body.size <= MAX_FRAME) { "mensagem grande demais: ${body.size}" }
        val n = body.size
        return byteArrayOf((n ushr 24).toByte(), (n ushr 16).toByte(), (n ushr 8).toByte(), n.toByte()) + body
    }

    /** Lê um quadro do fluxo; null se o fluxo acabou antes do primeiro byte. Quadro inválido = IllegalArgumentException. */
    fun readFrame(input: InputStream): CastMessage? = FrameReader(input).read()

    /**
     * Leitor que GUARDA o que já leu quando o soquete dá timeout no meio de um quadro (cast-3, 02/12/2026).
     * Porquê: com soTimeout curto (para conferir o silêncio), um quadro que chega em duas levas perdia os bytes já
     * lidos e o fluxo saía de sincronia. Como: [read] lança SocketTimeoutException SEM descartar nada; chamar de novo continua
     * de onde parou. [bytesRead] sobe a cada byte recebido, para quem vigia o silêncio saber que o aparelho ainda fala.
     */
    class FrameReader(private val input: InputStream) {
        private val head = ByteArray(4)
        private var headGot = 0
        private var body: ByteArray? = null
        private var bodyGot = 0
        var bytesRead = 0L
            private set

        fun read(): CastMessage? {
            while (headGot < 4) {
                val r = input.read(head, headGot, 4 - headGot)
                if (r < 0) {
                    if (headGot == 0) return null
                    throw IllegalArgumentException("conexão fechada no meio do quadro")
                }
                headGot += r; bytesRead += r
            }
            var buf = body
            if (buf == null) {
                val n = ((head[0].toInt() and 0xFF) shl 24) or ((head[1].toInt() and 0xFF) shl 16) or
                    ((head[2].toInt() and 0xFF) shl 8) or (head[3].toInt() and 0xFF)
                require(n in 0..MAX_FRAME) { "tamanho de quadro inválido: $n" }
                buf = ByteArray(n); body = buf; bodyGot = 0
            }
            while (bodyGot < buf.size) {
                val r = input.read(buf, bodyGot, buf.size - bodyGot)
                require(r >= 0) { "conexão fechada no meio do quadro" }
                bodyGot += r; bytesRead += r
            }
            headGot = 0; body = null
            return decode(buf)
        }
    }

    fun decode(b: ByteArray): CastMessage {
        var i = 0
        var source = ""; var dest = ""; var ns = ""; var payload = ""
        var type = 0
        var bin: ByteArray? = null
        while (i < b.size) {
            val (tag, afterTag) = readVarint(b, i); i = afterTag
            val field = (tag ushr 3).toInt()
            when ((tag and 7).toInt()) {
                0 -> { val (v, j) = readVarint(b, i); i = j; if (field == 5) type = v.toInt() }
                2 -> {
                    val (len, j) = readVarint(b, i)
                    require(len in 0..(b.size - j).toLong()) { "campo maior que a mensagem" }
                    val end = j + len.toInt()
                    if (field == 7) { bin = b.copyOfRange(j, end); i = end; continue }
                    val s = String(b, j, len.toInt(), Charsets.UTF_8)
                    i = end
                    when (field) { 2 -> source = s; 3 -> dest = s; 4 -> ns = s; 6 -> payload = s }
                }
                else -> throw IllegalArgumentException("tipo de campo não suportado: ${tag and 7}")
            }
        }
        require(type == 0 || (type == 1 && bin != null)) { "payload_type não suportado: $type" }
        return CastMessage(source, dest, ns, payload, if (type == 1) bin else null)
    }

    private fun varintField(out: ByteArrayOutputStream, field: Int, v: Long) {
        writeVarint(out, (field shl 3).toLong()); writeVarint(out, v)
    }

    private fun stringField(out: ByteArrayOutputStream, field: Int, s: String) {
        val bytes = s.toByteArray(Charsets.UTF_8)
        writeVarint(out, ((field shl 3) or 2).toLong()); writeVarint(out, bytes.size.toLong()); out.write(bytes)
    }

    private fun bytesField(out: ByteArrayOutputStream, field: Int, bytes: ByteArray) {
        writeVarint(out, ((field shl 3) or 2).toLong()); writeVarint(out, bytes.size.toLong()); out.write(bytes)
    }

    private fun writeVarint(out: ByteArrayOutputStream, value: Long) {
        var v = value
        while (v and 0x7FL.inv() != 0L) { out.write(((v and 0x7F) or 0x80).toInt()); v = v ushr 7 }
        out.write(v.toInt())
    }

    private fun readVarint(b: ByteArray, start: Int): Pair<Long, Int> {
        var result = 0L; var shift = 0; var i = start
        while (true) {
            require(i < b.size && shift < 64) { "varint truncado" }
            val x = b[i++].toInt() and 0xFF
            result = result or ((x and 0x7F).toLong() shl shift)
            if (x and 0x80 == 0) return result to i
            shift += 7
        }
    }
}
