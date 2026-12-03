package br.paulo.tvlauncher.cast

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.cert.X509Certificate
import org.junit.Assert.assertEquals

/** Certificados de teste feitos com o keytool do JDK (sem biblioteca extra) e o lado "aparelho" do deviceauth. */
object CastTestCerts {
    private fun run(vararg args: String, input: String? = null): String {
        val p = ProcessBuilder(listOf("keytool") + args).redirectErrorStream(true).start()
        if (input != null) p.outputStream.use { it.write(input.toByteArray()) }
        val out = p.inputStream.readBytes().toString(Charsets.UTF_8)
        assertEquals(out, 0, p.waitFor())
        return out
    }

    class Identity(val ks: KeyStore, val dir: File) {
        val cert: X509Certificate get() = ks.getCertificate("a") as X509Certificate
        val key: PrivateKey get() = ks.getKey("a", "changeit".toCharArray()) as PrivateKey
    }

    private fun load(f: File) = KeyStore.getInstance("PKCS12").apply { f.inputStream().use { load(it, "changeit".toCharArray()) } }

    /** Par de chaves com certificado autoassinado (CA=true se [ca]). */
    fun selfSigned(cn: String, validityDays: Int = 2, ca: Boolean = false): Identity {
        val dir = Files.createTempDirectory("cast").toFile(); val f = File(dir, "k.p12")
        val a = mutableListOf("-genkeypair", "-keystore", f.path, "-storetype", "PKCS12", "-alias", "a", "-keyalg", "RSA",
            "-keysize", "2048", "-dname", "CN=$cn", "-storepass", "changeit", "-validity", "$validityDays")
        if (ca) a += listOf("-ext", "bc:c")
        run(*a.toTypedArray())
        return Identity(load(f), dir)
    }

    /** Certificado de [cn] assinado por [issuer] (cadeia: cn <- issuer). */
    fun signedBy(issuer: Identity, cn: String, ca: Boolean): Identity {
        val dir = Files.createTempDirectory("cast").toFile(); val f = File(dir, "k.p12")
        val common = arrayOf("-keystore", f.path, "-storetype", "PKCS12", "-storepass", "changeit")
        run("-genkeypair", *common, "-alias", "a", "-keyalg", "RSA", "-keysize", "2048", "-dname", "CN=$cn", "-validity", "30")
        val csr = File(dir, "r.csr"); val crt = File(dir, "c.pem")
        run("-certreq", *common, "-alias", "a", "-file", csr.path)
        val ik = File(issuer.dir, "k.p12")
        val ext = if (ca) arrayOf("-ext", "bc:c") else emptyArray()
        run("-gencert", "-keystore", ik.path, "-storetype", "PKCS12", "-storepass", "changeit", "-alias", "a",
            "-infile", csr.path, "-outfile", crt.path, "-validity", "30", *ext)
        // reimporta cadeia: emissor depois o próprio
        val rootPem = File(dir, "i.pem")
        run("-exportcert", "-keystore", ik.path, "-storetype", "PKCS12", "-storepass", "changeit", "-alias", "a", "-file", rootPem.path, "-rfc")
        run("-importcert", *common, "-alias", "issuer", "-file", rootPem.path, "-noprompt")
        run("-importcert", *common, "-alias", "a", "-file", crt.path)
        return Identity(load(f), dir)
    }

    // ---- lado "aparelho" do deviceauth ----

    fun nonceOf(challenge: CastMessage): ByteArray {
        val outer = challenge.binary!!
        // DeviceAuthMessage.challenge (campo 1) -> AuthChallenge.sender_nonce (campo 2)
        val inner = field(outer, 1)!!
        return field(inner, 2)!!
    }

    /** Resposta do aparelho: assina nonce ‖ certificado TLS com a chave do certificado do aparelho. */
    fun authResponse(
        device: Identity, tlsLeafDer: ByteArray, nonce: ByteArray, intermediates: List<ByteArray> = emptyList(),
        sha256: Boolean = true, echoNonce: ByteArray = nonce, signWith: PrivateKey = device.key,
    ): CastMessage {
        val sig = Signature.getInstance(if (sha256) "SHA256withRSA" else "SHA1withRSA").run {
            initSign(signWith); update(nonce); update(tlsLeafDer); sign()
        }
        val r = ByteArrayOutputStream()
        bytes(r, 1, sig); bytes(r, 2, device.cert.encoded)
        intermediates.forEach { bytes(r, 3, it) }
        varint(r, 4, 1); bytes(r, 5, echoNonce); varint(r, 6, if (sha256) 1 else 0)
        val outer = ByteArrayOutputStream(); bytes(outer, 2, r.toByteArray())
        return CastMessage("receiver-0", "sender-0", CastProtocol.NS_DEVICEAUTH, "", outer.toByteArray())
    }

    fun authError(): CastMessage {
        val e = ByteArrayOutputStream(); varint(e, 1, 1)
        val outer = ByteArrayOutputStream(); bytes(outer, 3, e.toByteArray())
        return CastMessage("receiver-0", "sender-0", CastProtocol.NS_DEVICEAUTH, "", outer.toByteArray())
    }

    private fun field(b: ByteArray, want: Int): ByteArray? {
        var i = 0
        fun v(): Int { var r = 0; var s = 0; while (true) { val x = b[i++].toInt() and 0xFF; r = r or ((x and 0x7F) shl s); if (x and 0x80 == 0) return r; s += 7 } }
        while (i < b.size) {
            val tag = v(); val f = tag ushr 3
            if (tag and 7 == 0) v() else { val n = v(); if (f == want) return b.copyOfRange(i, i + n); i += n }
        }
        return null
    }
    private fun w(o: ByteArrayOutputStream, x: Int) { var v = x; while (v > 0x7F) { o.write((v and 0x7F) or 0x80); v = v ushr 7 }; o.write(v) }
    private fun bytes(o: ByteArrayOutputStream, f: Int, b: ByteArray) { w(o, (f shl 3) or 2); w(o, b.size); o.write(b) }
    private fun varint(o: ByteArrayOutputStream, f: Int, x: Int) { w(o, f shl 3); w(o, x) }
}
