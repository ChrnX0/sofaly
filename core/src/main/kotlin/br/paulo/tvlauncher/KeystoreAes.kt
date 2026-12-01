package br.paulo.tvlauncher

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Segredo guardado cifrado com uma chave AES-256/GCM do AndroidKeyStore (enxugamento da G, 01/12/2026).
 *
 * Por quê: a mesma receita (pegar ou criar a chave pelo apelido, cifrar com IV novo, decifrar com tag de 128 bits) estava
 * copiada em oito lugares (AdGuard, UniFi, Home Assistant, túnel, relay, painel HTTPS, fontes do player, IA da Sofy);
 * uma correção numa cópia não chegava nas outras.
 * Como: cada dono continua com o SEU apelido e o SEU formato de gravação (IV separado ou na frente do arquivo), então
 * nada muda no que já está gravado nas TVs. A chave nunca sai do Keystore; texto claro nunca vai para o log.
 */
object KeystoreAes {
    private const val PROVEDOR = "AndroidKeyStore"
    private const val TAG_BITS = 128

    /** A chave do [apelido], criada na primeira vez. */
    fun chave(apelido: String): SecretKey {
        val ks = KeyStore.getInstance(PROVEDOR).apply { load(null) }
        (ks.getEntry(apelido, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVEDOR)
        g.init(KeyGenParameterSpec.Builder(apelido, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).build())
        return g.generateKey()
    }

    /** Cifrado + IV (o Keystore sorteia um IV novo a cada vez). */
    class Selado(val dados: ByteArray, val iv: ByteArray) {
        val dadosB64: String get() = Base64.encodeToString(dados, Base64.NO_WRAP)
        val ivB64: String get() = Base64.encodeToString(iv, Base64.NO_WRAP)
    }

    fun cifrar(apelido: String, claro: ByteArray): Selado {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, chave(apelido)) }
        val dados = c.doFinal(claro)
        return Selado(dados, c.iv)
    }

    /** Lança exceção se a chave sumiu ou o dado foi mexido (a tag GCM não confere): o dono decide o que fazer. */
    fun decifrar(apelido: String, dados: ByteArray, iv: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, chave(apelido), GCMParameterSpec(TAG_BITS, iv))
        return c.doFinal(dados)
    }

    /** O mesmo, com dado e IV em Base64 (NO_WRAP), como ficam nas preferências. */
    fun decifrarB64(apelido: String, dadosB64: String, ivB64: String): ByteArray =
        decifrar(apelido, Base64.decode(dadosB64, Base64.NO_WRAP), Base64.decode(ivB64, Base64.NO_WRAP))
}
