package br.paulo.tvlauncher.input

import android.content.Context
import android.provider.Settings
import java.io.File
import java.security.MessageDigest
import java.util.Locale

/**
 * Frases já faladas pela leitura do foco, guardadas em áudio (10/12/2026). No boot o motor de voz do Google leva ~30 s
 * para carregar a voz (Sala: conecta em +8,6 s do nosso processo e só fala em +38,7 s, CPU disputada), e quem depende
 * do leitor ficava esse tempo sem ouvir nada. [VozFoco] grava cada frase dita (synthesizeToFile, com o motor já quente)
 * e, enquanto o motor ainda abre, toca a gravação da mesma frase sem esperar por ele.
 *
 * A chave junta a frase com o que muda o som dela (idioma, motor, velocidade e tom escolhidos no sistema): trocar
 * qualquer um faz a gravação velha não servir mais, e ela some pela poda. Fica no cache (o sistema pode apagar; aí a
 * 1ª fala volta a esperar o motor, como antes).
 */
object SpokenPhraseCache {
    const val DIR = "voz-frases"
    const val MAX_FILES = 40
    const val MAX_BYTES = 6L * 1024 * 1024
    // Frase longa quase nunca se repete (texto de descrição, notícia): não vale gravar.
    const val MAX_CHARS = 160
    private const val EXT = ".wav"
    private const val TMP = ".tmp"

    /** Chave pura (testável sem Android): a frase e tudo que muda como ela soa. */
    fun key(phrase: String, locale: String, engine: String?, rate: String?, pitch: String?): String {
        val d = MessageDigest.getInstance("SHA-1").digest("v1\n$locale\n$engine\n$rate\n$pitch\n$phrase".toByteArray())
        return d.joinToString("") { "%02x".format(it) }
    }

    fun keyFor(c: Context, phrase: String): String {
        val cr = c.contentResolver
        fun s(n: String) = runCatching { Settings.Secure.getString(cr, n) }.getOrNull()
        return key(phrase, Locale.getDefault().toLanguageTag(), s("tts_default_synth"), s("tts_default_rate"), s("tts_default_pitch"))
    }

    fun dir(c: Context) = File(c.cacheDir, DIR)

    /** A gravação desta chave, se existe (e marca o uso, para a poda guardar as mais usadas). */
    fun find(c: Context, key: String): File? {
        val f = File(dir(c), key + EXT)
        if (!f.isFile || f.length() == 0L) return null
        f.setLastModified(System.currentTimeMillis())
        return f
    }

    /** Arquivo provisório onde o motor grava; só vira gravação em [commit], quando a síntese termina inteira. */
    fun temp(c: Context, key: String): File = File(dir(c).apply { mkdirs() }, key + TMP)

    fun commit(c: Context, key: String) {
        val t = File(dir(c), key + TMP)
        if (!t.isFile || t.length() == 0L) { t.delete(); return }
        t.renameTo(File(dir(c), key + EXT))
        prune(dir(c), MAX_FILES, MAX_BYTES)
    }

    fun discard(c: Context, key: String) { File(dir(c), key + TMP).delete() }

    /** Guarda as usadas mais recentemente até [maxFiles] e [maxBytes]; apaga o resto. */
    fun prune(d: File, maxFiles: Int, maxBytes: Long) {
        val todas = d.listFiles { f -> f.name.endsWith(EXT) }?.sortedByDescending { it.lastModified() } ?: return
        var n = 0; var bytes = 0L
        for (f in todas) {
            if (n < maxFiles && bytes + f.length() <= maxBytes) { n++; bytes += f.length() } else f.delete()
        }
    }
}
