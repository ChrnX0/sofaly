package br.paulo.tvlauncher.cast

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Date

/**
 * Prova de identidade do aparelho Cast (canal deviceauth), sem o SDK do Google. Corrige o cast-1 (02/12/2026).
 * Porquê: o certificado TLS do Chromecast é autoassinado e de vida curta (o Open Screen exige no máx. 4 dias e o
 * repurposa só como validade da assinatura), então fixá-lo por impressão digital quebra quando ele gira. O certificado
 * ESTÁVEL do aparelho vem na resposta do desafio, assinado por ele sobre nonce + certificado TLS.
 * Para quê: reconhecer o mesmo aparelho para sempre e recusar um impostor, sem enfraquecer o TLS.
 * Como: mandamos AuthChallenge (nonce aleatório); o aparelho responde AuthResponse com assinatura de (nonce ‖ DER do
 * certificado TLS que vimos), seu certificado e os intermediários. Conferimos: nonce devolvido, validade do certificado
 * TLS (≤ 4 dias), assinatura RSA PKCS#1 com a chave do certificado do aparelho, e se a cadeia chega a uma raiz Cast.
 * Fontes (lidas em 02/12/2026): openscreen cast/common/channel/proto/cast_channel.proto e
 * cast/common/certificate/cast_auth_util.cc (VerifyTLSCertificateValidity, AuthenticateChallengeReplyImpl).
 * NÃO verificado com Chromecast real (só com cadeia de teste): por isso [Result.certified] é informação e quem
 * conecta decide se exige (ver [CastConnection]).
 * Liga com: [CastConnection] (usa depois do TLS e antes de qualquer outra mensagem), [CastRoots], [CastPins] (guarda
 * [Result.fingerprint]).
 */
object CastDeviceAuth {
    const val NONCE_BYTES = 16
    private const val MAX_TLS_CERT_DAYS = 4L
    private const val MAX_FRAME_FIELDS = 64

    class AuthException(message: String) : Exception(message)

    class Result(
        /** SHA-256 (hex com ':') do certificado ESTÁVEL do aparelho: é isto que se fixa. */
        val fingerprint: String,
        /** A cadeia do aparelho chega a uma raiz Cast conhecida (e está dentro da validade). */
        val certified: Boolean,
    )

    fun fingerprint(der: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(der).joinToString(":") { "%02X".format(it) }

    /** DeviceAuthMessage{challenge{RSASSA_PKCS1v15, nonce, SHA256}} dentro de uma CastMessage binária. */
    fun challenge(nonce: ByteArray): CastMessage {
        val inner = ByteArrayOutputStream()
        varint(inner, 1, 1)               // signature_algorithm = RSASSA_PKCS1v15
        bytes(inner, 2, nonce)            // sender_nonce
        varint(inner, 3, 1)               // hash_algorithm = SHA256
        val outer = ByteArrayOutputStream()
        bytes(outer, 1, inner.toByteArray())   // DeviceAuthMessage.challenge
        return CastMessage(CastProtocol.SENDER, CastProtocol.PLATFORM, CastProtocol.NS_DEVICEAUTH, "", outer.toByteArray())
    }

    /**
     * Confere a resposta. [tlsLeafDer] = certificado que o TLS apresentou. [roots] injetável para teste.
     * Qualquer falha de prova = [AuthException] (o chamador fecha a conexão sem mandar mais nada).
     */
    fun verify(
        reply: CastMessage, nonce: ByteArray, tlsLeafDer: ByteArray, nowMs: Long,
        roots: List<X509Certificate> = CastRoots.all,
    ): Result {
        val body = reply.binary ?: throw AuthException("resposta de identidade sem corpo binário")
        val msg = parseMessage(body)
        msg.error?.let { throw AuthException("aparelho recusou o desafio (erro $it)") }
        val r = msg.response ?: throw AuthException("resposta de identidade vazia")

        val cf = CertificateFactory.getInstance("X.509")
        val now = Date(nowMs)
        fun cert(der: ByteArray): X509Certificate = try {
            cf.generateCertificate(ByteArrayInputStream(der)) as X509Certificate
        } catch (e: Exception) { throw AuthException("certificado ilegível") }

        // 1) o certificado TLS vale agora e não vive mais que 4 dias (a validade dele é a da assinatura)
        val tls = cert(tlsLeafDer)
        if (now.before(tls.notBefore)) throw AuthException("certificado TLS ainda não começou a valer")
        if (now.after(tls.notAfter)) throw AuthException("certificado TLS vencido")
        if (tls.notAfter.time > nowMs + MAX_TLS_CERT_DAYS * 86_400_000L) throw AuthException("certificado TLS vive tempo demais")

        // 2) o nonce devolvido é o nosso
        if (!r.nonce.contentEquals(nonce)) throw AuthException("nonce devolvido não confere")

        // 3) assinatura sobre nonce ‖ certificado TLS, com a chave do certificado do aparelho
        if (r.signatureAlgorithm != 1) throw AuthException("algoritmo de assinatura não suportado: ${r.signatureAlgorithm}")
        val device = cert(r.deviceCert ?: throw AuthException("sem certificado do aparelho"))
        val alg = if (r.hashAlgorithm == 1) "SHA256withRSA" else "SHA1withRSA"
        val okSig = try {
            Signature.getInstance(alg).run {
                initVerify(device.publicKey); update(r.nonce); update(tlsLeafDer); verify(r.signature)
            }
        } catch (e: Exception) { false }
        if (!okSig) throw AuthException("assinatura de identidade não confere")

        return Result(fingerprint(device.encoded), chainsToRoot(device, r.intermediates.map(::cert), roots, now))
    }

    /** Cada certificado assinado pelo seguinte e o último por uma raiz; todos dentro da validade. Sem PKIX de propósito (extensões críticas da Cast). */
    fun chainsToRoot(device: X509Certificate, intermediates: List<X509Certificate>, roots: List<X509Certificate>, now: Date): Boolean = try {
        var cur = device
        for (next in intermediates) {
            cur.checkValidity(now); cur.verify(next.publicKey); cur = next
        }
        cur.checkValidity(now)
        roots.any { root -> runCatching { root.checkValidity(now); cur.verify(root.publicKey) }.isSuccess }
    } catch (e: Exception) { false }

    // ---- protobuf mínimo ----

    private class Response(
        val signature: ByteArray, val deviceCert: ByteArray?, val intermediates: List<ByteArray>,
        val signatureAlgorithm: Int, val nonce: ByteArray, val hashAlgorithm: Int,
    )

    private class Message(val response: Response?, val error: Int?)

    private fun parseMessage(b: ByteArray): Message {
        var response: Response? = null; var error: Int? = null
        fields(b) { f, wire, v, sub ->
            if (f == 2 && wire == 2) response = parseResponse(sub!!)
            if (f == 3 && wire == 2) fields(sub!!) { f2, w2, v2, _ -> if (f2 == 1 && w2 == 0) error = v2.toInt() }
        }
        return Message(response, error)
    }

    private fun parseResponse(b: ByteArray): Response {
        var sig = ByteArray(0); var dev: ByteArray? = null; val inter = mutableListOf<ByteArray>()
        var alg = 1; var nonce = ByteArray(0); var hash = 0
        fields(b) { f, wire, v, sub ->
            when {
                f == 1 && wire == 2 -> sig = sub!!
                f == 2 && wire == 2 -> dev = sub
                f == 3 && wire == 2 -> inter += sub!!
                f == 4 && wire == 0 -> alg = v.toInt()
                f == 5 && wire == 2 -> nonce = sub!!
                f == 6 && wire == 0 -> hash = v.toInt()
            }
        }
        return Response(sig, dev, inter, alg, nonce, hash)
    }

    /** Percorre os campos de uma mensagem protobuf; campos de tipos que não usamos são pulados ou recusados. */
    private fun fields(b: ByteArray, visit: (field: Int, wire: Int, varint: Long, bytes: ByteArray?) -> Unit) {
        var i = 0; var count = 0
        fun varintAt(): Long {
            var r = 0L; var shift = 0
            while (true) {
                if (i >= b.size || shift >= 64) throw AuthException("resposta de identidade truncada")
                val x = b[i++].toInt() and 0xFF
                r = r or ((x and 0x7F).toLong() shl shift)
                if (x and 0x80 == 0) return r
                shift += 7
            }
        }
        while (i < b.size) {
            if (++count > MAX_FRAME_FIELDS) throw AuthException("resposta de identidade com campos demais")
            val tag = varintAt()
            val f = (tag ushr 3).toInt(); val wire = (tag and 7).toInt()
            when (wire) {
                0 -> visit(f, 0, varintAt(), null)
                2 -> {
                    val len = varintAt()
                    if (len < 0 || len > b.size - i) throw AuthException("campo maior que a mensagem")
                    visit(f, 2, 0, b.copyOfRange(i, i + len.toInt())); i += len.toInt()
                }
                else -> throw AuthException("tipo de campo não suportado: $wire")
            }
        }
    }

    private fun varint(out: ByteArrayOutputStream, field: Int, v: Int) { wv(out, (field shl 3).toLong()); wv(out, v.toLong()) }
    private fun bytes(out: ByteArrayOutputStream, field: Int, b: ByteArray) {
        wv(out, ((field shl 3) or 2).toLong()); wv(out, b.size.toLong()); out.write(b)
    }
    private fun wv(out: ByteArrayOutputStream, value: Long) {
        var v = value
        while (v and 0x7FL.inv() != 0L) { out.write(((v and 0x7F) or 0x80).toInt()); v = v ushr 7 }
        out.write(v.toInt())
    }
}
