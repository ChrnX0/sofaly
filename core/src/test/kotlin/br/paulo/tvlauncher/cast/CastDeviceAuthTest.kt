package br.paulo.tvlauncher.cast

import java.util.Date
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class CastDeviceAuthTest {
    private val now get() = System.currentTimeMillis()
    private val nonce = ByteArray(16) { (it * 7).toByte() }

    @Test fun desafioLevaNonceEAlgoritmo() {
        val c = CastDeviceAuth.challenge(nonce)
        assertEquals(CastProtocol.NS_DEVICEAUTH, c.namespace); assertEquals("receiver-0", c.destination)
        assertEquals(nonce.toList(), CastTestCerts.nonceOf(c).toList())
        assertTrue(CastWire.decode(CastWire.encode(c)).binary!!.isNotEmpty())
    }

    @Test fun respostaBoaPassaEDaAImpressaoDoCertificadoDoAparelho() {
        val tls = CastTestCerts.selfSigned("tls"); val dev = CastTestCerts.selfSigned("dev")
        for (sha256 in listOf(true, false)) {
            val r = CastDeviceAuth.verify(CastTestCerts.authResponse(dev, tls.cert.encoded, nonce, sha256 = sha256), nonce, tls.cert.encoded, now, emptyList())
            assertEquals(CastDeviceAuth.fingerprint(dev.cert.encoded), r.fingerprint)
            assertFalse(r.certified)   // sem raiz conhecida
        }
    }

    private fun falha(m: CastMessage, tls: CastTestCerts.Identity, n: ByteArray = nonce, at: Long = now) =
        assertThrows(CastDeviceAuth.AuthException::class.java) { CastDeviceAuth.verify(m, n, tls.cert.encoded, at, emptyList()) }

    @Test fun recusaAssinaturaDeOutraChave() {
        val tls = CastTestCerts.selfSigned("tls"); val dev = CastTestCerts.selfSigned("dev"); val outra = CastTestCerts.selfSigned("o")
        falha(CastTestCerts.authResponse(dev, tls.cert.encoded, nonce, signWith = outra.key), tls)
    }

    @Test fun recusaAssinaturaSobreOutroCertificadoTls() {   // intermediário que reaproveita a resposta numa conexão TLS dele
        val tls = CastTestCerts.selfSigned("tls"); val mitm = CastTestCerts.selfSigned("mitm"); val dev = CastTestCerts.selfSigned("dev")
        val resposta = CastTestCerts.authResponse(dev, tls.cert.encoded, nonce)
        falha(resposta, mitm)
    }

    @Test fun recusaNonceDiferente() {
        val tls = CastTestCerts.selfSigned("tls"); val dev = CastTestCerts.selfSigned("dev")
        falha(CastTestCerts.authResponse(dev, tls.cert.encoded, nonce, echoNonce = ByteArray(16)), tls)
        falha(CastTestCerts.authResponse(dev, tls.cert.encoded, nonce), tls, n = ByteArray(16) { 9 })
    }

    @Test fun recusaErroDoAparelhoEMensagemVaziaOuTruncada() {
        val tls = CastTestCerts.selfSigned("tls")
        falha(CastTestCerts.authError(), tls)
        falha(CastMessage("r", "s", CastProtocol.NS_DEVICEAUTH, "", ByteArray(0)), tls)
        falha(CastMessage("r", "s", CastProtocol.NS_DEVICEAUTH, "texto"), tls)                   // sem corpo binário
        falha(CastMessage("r", "s", CastProtocol.NS_DEVICEAUTH, "", byteArrayOf(0x12, 0x7F, 1)), tls) // campo maior que a mensagem
    }

    @Test fun certificadoTlsDeVidaLongaOuForaDaValidadeEhRecusado() {
        val dev = CastTestCerts.selfSigned("dev")
        val longo = CastTestCerts.selfSigned("longo", validityDays = 30)
        falha(CastTestCerts.authResponse(dev, longo.cert.encoded, nonce), longo)           // > 4 dias
        val tls = CastTestCerts.selfSigned("tls")
        val r = CastTestCerts.authResponse(dev, tls.cert.encoded, nonce)
        falha(r, tls, at = now + 3 * 86_400_000L + 1)                                         // depois de vencer? (validade 2 d)
        falha(r, tls, at = now - 2 * 86_400_000L)                                             // antes de começar
    }

    @Test fun cadeiaAteARaizConferePorAssinaturaEmCadaElo() {
        val raiz = CastTestCerts.selfSigned("raiz", validityDays = 30, ca = true)
        val inter = CastTestCerts.signedBy(raiz, "inter", ca = true)
        val dev = CastTestCerts.signedBy(inter, "dev", ca = false)
        val d = Date(now)
        assertTrue(CastDeviceAuth.chainsToRoot(dev.cert, listOf(inter.cert), listOf(raiz.cert), d))
        assertFalse("sem o intermediário a cadeia não fecha", CastDeviceAuth.chainsToRoot(dev.cert, emptyList(), listOf(raiz.cert), d))
        val outraRaiz = CastTestCerts.selfSigned("outra", validityDays = 30, ca = true)
        assertFalse(CastDeviceAuth.chainsToRoot(dev.cert, listOf(inter.cert), listOf(outraRaiz.cert), d))
        assertFalse("vencido", CastDeviceAuth.chainsToRoot(dev.cert, listOf(inter.cert), listOf(raiz.cert), Date(now + 400L * 86_400_000L)))
        // fim a fim: verify() com essa raiz de teste marca como certificado
        val tls = CastTestCerts.selfSigned("tls")
        val res = CastDeviceAuth.verify(CastTestCerts.authResponse(dev, tls.cert.encoded, nonce, listOf(inter.cert.encoded)), nonce, tls.cert.encoded, now, listOf(raiz.cert))
        assertTrue(res.certified)
    }

    @Test fun raizesEmbutidasSaoAsDoOpenScreen() {
        val r = CastRoots.all
        assertEquals(2, r.size)
        assertTrue(r[0].subjectX500Principal.name.contains("CN=Cast Root CA"))
        assertTrue(r[1].subjectX500Principal.name.contains("CN=Eureka Root CA"))
        val sha = { c: java.security.cert.X509Certificate -> java.security.MessageDigest.getInstance("SHA-256").digest(c.encoded).joinToString("") { "%02x".format(it) } }
        assertEquals("809af14700b3fe2611ad597eb1584d6354313b64ccdb3390f097fa3e5826d6ca", sha(r[0]))
        assertEquals("caf6d1e37b532203e01a76bf07187bb731ccd38801565ab2211a2c0ab7f3bc46", sha(r[1]))
        r.forEach { it.checkValidity(Date(now)); assertNotNull(it.publicKey) }
        // cada raiz é autoassinada
        r.forEach { it.verify(it.publicKey) }
    }

    /**
     * Cadeias de Chromecast REAIS (geração 1: Eureka Root CA; geração 2: Cast Root CA), dados de teste públicos do Open Screen
     * (openscreen/test/data/cast/common/certificate/chromecast_gen1.pem e chromecast_gen2.pem, licença BSD do Chromium, lidos
     * em 02/12/2026). Prova a verificação com as raízes de verdade, assinaturas SHA-1 e extensões reais, sem PKIX.
     * A data é fixa porque o intermediário da geração 2 venceu em 09/03/2025.
     */
    private fun cadeia(arquivo: String): List<java.security.cert.X509Certificate> =
        javaClass.getResourceAsStream("/cast/$arquivo")!!.use {
            java.security.cert.CertificateFactory.getInstance("X.509").generateCertificates(it).map { c -> c as java.security.cert.X509Certificate }
        }

    @Test fun cadeiasRealDeChromecastGeracao1e2ChegamNasRaizesDeVerdade() {
        val quando = Date(java.time.LocalDate.of(2020, 1, 1).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli())
        for (f in listOf("chromecast_gen1.pem", "chromecast_gen2.pem")) {
            val c = cadeia(f)
            assertEquals(f, 2, c.size)
            assertTrue("$f deveria fechar nas raízes embutidas", CastDeviceAuth.chainsToRoot(c[0], listOf(c[1]), CastRoots.all, quando))
            assertFalse("$f sem o intermediário não fecha", CastDeviceAuth.chainsToRoot(c[0], emptyList(), CastRoots.all, quando))
        }
        // hoje (12/2026) o intermediário da geração 2 está vencido: a checagem de validade funciona com dados reais
        val gen2 = cadeia("chromecast_gen2.pem")
        assertFalse(CastDeviceAuth.chainsToRoot(gen2[0], listOf(gen2[1]), CastRoots.all, Date(System.currentTimeMillis())))
        // a geração 1 não fecha na raiz errada
        val gen1 = cadeia("chromecast_gen1.pem")
        assertFalse(CastDeviceAuth.chainsToRoot(gen1[0], listOf(gen1[1]), listOf(CastRoots.all[0]), quando))
    }
}
