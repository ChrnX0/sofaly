package br.paulo.onetv.celular.fluxos

import java.io.InputStream
import java.io.OutputStream
import java.security.Key
import java.security.KeyStore
import java.security.KeyStoreSpi
import java.security.Provider
import java.security.SecureRandom
import java.security.Security
import java.security.cert.Certificate
import java.security.spec.AlgorithmParameterSpec
import java.util.Collections
import java.util.Date
import java.util.Enumeration
import javax.crypto.KeyGenerator
import javax.crypto.KeyGeneratorSpi
import javax.crypto.SecretKey

/**
 * "AndroidKeyStore" de mentira para os testes de fluxo do celular (checklist 406, 03/12/2026). O Robolectric não traz
 * o chaveiro do Android, e a chave de aparelho (ChaveAparelho) e as chaves do relay (RelayCelular) são cifradas com uma
 * chave dele: sem chaveiro, guardar a chave de aparelho falha e o reentrar sem PIN nunca roda.
 * Mesma ideia do ChaveiroDeTeste do app da TV: chaves na memória, AES comum do Java. Só para teste.
 */
object FakeKeystore {
    private val keys = Collections.synchronizedMap(HashMap<String, SecretKey>())

    fun install() {
        if (Security.getProvider("AndroidKeyStore") != null) return
        Security.addProvider(Fornecedor())
    }

    private class Fornecedor : Provider("AndroidKeyStore", 1.0, "chaveiro de teste do celular") {
        init {
            put("KeyStore.AndroidKeyStore", Store::class.java.name)
            put("KeyGenerator.AES", Generator::class.java.name)
        }
    }

    class Store : KeyStoreSpi() {
        override fun engineGetKey(alias: String, password: CharArray?): Key? = keys[alias]
        override fun engineGetEntry(alias: String, protParam: KeyStore.ProtectionParameter?): KeyStore.Entry? =
            keys[alias]?.let { KeyStore.SecretKeyEntry(it) }
        override fun engineGetCertificateChain(alias: String?): Array<Certificate>? = null
        override fun engineGetCertificate(alias: String?): Certificate? = null
        override fun engineGetCreationDate(alias: String?): Date? = if (keys.containsKey(alias)) Date() else null
        override fun engineSetKeyEntry(alias: String, key: Key, password: CharArray?, chain: Array<out Certificate>?) {
            keys[alias] = key as SecretKey
        }
        override fun engineSetKeyEntry(alias: String?, key: ByteArray?, chain: Array<out Certificate>?) = throw UnsupportedOperationException()
        override fun engineSetCertificateEntry(alias: String?, cert: Certificate?) = throw UnsupportedOperationException()
        override fun engineDeleteEntry(alias: String) { keys.remove(alias) }
        override fun engineAliases(): Enumeration<String> = Collections.enumeration(keys.keys.toList())
        override fun engineContainsAlias(alias: String): Boolean = keys.containsKey(alias)
        override fun engineSize(): Int = keys.size
        override fun engineIsKeyEntry(alias: String): Boolean = keys.containsKey(alias)
        override fun engineIsCertificateEntry(alias: String?): Boolean = false
        override fun engineGetCertificateAlias(cert: Certificate?): String? = null
        override fun engineStore(stream: OutputStream?, password: CharArray?) {}
        override fun engineLoad(stream: InputStream?, password: CharArray?) {}
        override fun engineLoad(param: KeyStore.LoadStoreParameter?) {}
    }

    class Generator : KeyGeneratorSpi() {
        private var alias: String? = null
        private var bits = 256
        override fun engineInit(random: SecureRandom?) {}
        override fun engineInit(params: AlgorithmParameterSpec?, random: SecureRandom?) {
            // android.security.keystore.KeyGenParameterSpec, lido por reflexão.
            alias = params?.javaClass?.getMethod("getKeystoreAlias")?.invoke(params) as? String
            (params?.javaClass?.getMethod("getKeySize")?.invoke(params) as? Int)?.takeIf { it > 0 }?.let { bits = it }
        }
        override fun engineInit(keysize: Int, random: SecureRandom?) { bits = keysize }
        override fun engineGenerateKey(): SecretKey {
            val k = KeyGenerator.getInstance("AES", "SunJCE").apply { init(bits) }.generateKey()
            alias?.let { keys[it] = k }
            return k
        }
    }
}
