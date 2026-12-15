package br.paulo.tvlauncher.input

import android.content.Context
import android.provider.Settings
import android.util.Log
import br.paulo.tvlauncher.Fundo
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Frases já faladas pela leitura do foco, guardadas em áudio (10/12/2026). No boot o motor de voz do Google leva ~30 s
 * para carregar a voz (Sala: conecta em +8,6 s do nosso processo e só fala em +38,7 s, CPU disputada), e quem depende
 * do leitor ficava esse tempo sem ouvir nada. [VozFoco] grava cada frase dita (synthesizeToFile, com o motor já quente)
 * e, enquanto o motor ainda abre, toca a gravação da mesma frase sem esperar por ele.
 *
 * A chave junta a frase com o que muda o som dela (idioma, motor, velocidade e tom escolhidos no sistema): trocar
 * qualquer um faz a gravação velha não servir mais, e ela some pela poda. Fica no cache (o sistema pode apagar; aí a
 * 1ª fala volta a esperar o motor, como antes).
 *
 * Disco nunca na thread da tela (DiscoNasTelasCasaTest): a lista de gravações fica em memória ([aquecer] lê a pasta
 * na [fila]) e marcar uso, gravar e podar também rodam na fila. Antes de a lista carregar, toda frase conta como nova.
 */
object SpokenPhraseCache {
    private const val TAG = "TvLauncher.Voz"
    const val DIR = "voz-frases"
    const val MAX_FILES = 40
    const val MAX_BYTES = 6L * 1024 * 1024
    // Frase longa quase nunca se repete (texto de descrição, notícia): não vale gravar.
    const val MAX_CHARS = 160
    private const val EXT = ".wav"
    private const val TMP = ".tmp"

    val fila = Fundo.Fila("voz-frases")
    private val conhecidas = ConcurrentHashMap.newKeySet<String>()
    @Volatile private var carregada = false
    @Volatile private var carregando = false

    /** Quem espera a lista: chamado na fila quando ela termina de carregar (a 1ª fala do boot pode chegar antes). */
    @Volatile var aoCarregar: (() -> Unit)? = null

    /** Para o log: a lista já leu a pasta, e quantas gravações conhece. */
    val pronta: Boolean get() = carregada
    val total: Int get() = conhecidas.size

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

    /** Para os testes: cada teste tem pasta de cache nova, então a lista em memória também recomeça. */
    fun esquecer() { conhecidas.clear(); carregada = false; carregando = false }

    /** Lê a pasta na fila (uma vez por processo). */
    fun aquecer(c: Context) {
        if (carregada || carregando) return
        carregando = true
        val app = c.applicationContext
        fila.rodar {
            // Uma falha ao ler a pasta não pode deixar [carregando] preso: aí nenhuma leitura nova seria tentada e toda
            // frase contaria como nova até reiniciar o processo.
            try {
                val d = dir(app).apply { mkdirs() }
                d.listFiles()?.forEach { f ->
                    if (f.name.endsWith(EXT)) conhecidas += f.name.removeSuffix(EXT) else if (f.name.endsWith(TMP)) f.delete()
                }
                carregada = true
            } finally { carregando = false }
            Log.i(TAG, "gravações conhecidas: ${conhecidas.size}")
            runCatching { aoCarregar?.invoke() }
        }
    }

    /** A gravação desta chave, se a lista em memória a conhece (sem tocar no disco); marca o uso na fila. */
    fun find(c: Context, key: String): File? {
        if (key !in conhecidas) { aquecer(c); return null }
        val f = File(dir(c), key + EXT)
        fila.rodar { f.setLastModified(System.currentTimeMillis()) }
        return f
    }

    /** Arquivo provisório onde o motor grava; só vira gravação em [commit], quando a síntese termina inteira. */
    fun temp(c: Context, key: String): File = File(dir(c).apply { mkdirs() }, key + TMP)

    fun commit(c: Context, key: String) {
        val t = File(dir(c), key + TMP)
        if (!t.isFile || t.length() == 0L) { t.delete(); return }
        if (t.renameTo(File(dir(c), key + EXT))) { conhecidas += key; Log.i(TAG, "frase gravada (${conhecidas.size})") }
        prune(dir(c), MAX_FILES, MAX_BYTES)
    }

    /** A chave de uma gravação ([find] devolve o arquivo com este nome). */
    fun keyOf(f: File): String = f.name.removeSuffix(EXT)

    /**
     * A gravação não tocou (o sistema limpou o cache, ou o arquivo está estragado): sai da lista e do disco, para a mesma
     * frase não tentar de novo uma gravação que não existe. Chamar fora da thread da tela.
     */
    fun forget(c: Context, key: String) {
        conhecidas -= key
        File(dir(c), key + EXT).delete()
    }

    fun discard(c: Context, key: String) { File(dir(c), key + TMP).delete() }

    /** Guarda as usadas mais recentemente até [maxFiles] e [maxBytes]; apaga o resto. */
    fun prune(d: File, maxFiles: Int, maxBytes: Long) {
        val todas = d.listFiles { f -> f.name.endsWith(EXT) }?.sortedByDescending { it.lastModified() } ?: return
        var n = 0; var bytes = 0L
        for (f in todas) {
            if (n < maxFiles && bytes + f.length() <= maxBytes) { n++; bytes += f.length() }
            else if (f.delete()) conhecidas -= f.name.removeSuffix(EXT)
        }
    }
}
