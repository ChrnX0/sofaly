package br.paulo.tvlauncher

import android.content.Context
import android.os.Environment
import android.os.SystemClock
import android.util.Log
import java.io.File

/**
 * Onde guardar o que NÃO é exclusivo do aparelho (Paulo, 29/11/2026: "não temos memória interna no Chromecast; qualquer
 * coisa que não for exclusiva do device a gente salva no pendrive").
 *
 * Porquê: o Chromecast tem 3,9 GB e a Sala vive com ~700 MB livres; cache e catálogo que podem ser baixados de novo não
 * precisam ocupar esse pouco. Para quê: sobra espaço para atualizar apps e o próprio Sofaly sem "memória cheia".
 * Como: a pasta PRIVADA do app no pen drive comum (`<pen>/Android/data/<pacote>/files|cache/<area>`), que o Android dá
 * sem pedir permissão e apaga se o app sair. Sem pen drive (ou com pouco espaço nele), a pasta interna de sempre.
 *
 * Fica SEMPRE no interno o que é da TV: preferências, chaves (Keystore, adb, TLS, túnel), contas e senhas, Device Owner,
 * e o que a HOME lê ao acordar (ícones): pen drive lento ou tirado não pode travar nem deixar a TV sem senha.
 * O pen drive é FAT sem cifra: quem tira o pen drive lê o que estiver nele, então só vai para lá o que não é segredo
 * (backups já saem cifrados). Ver [ExternalStoreRules].
 */
object ExternalStore {
    private const val TAG = "TvLauncher.Pen"

    @Volatile private var cache: Pair<Long, File?>? = null
    @Volatile private var cacheFiles: Pair<Long, File?>? = null

    /**
     * Pasta de CACHE da [area] (dá para baixar de novo; some se o pen drive sair, e tudo bem). [interno] é a pasta que
     * valia antes: é para onde volta quando não há pen drive. Com o pen drive em uso, [limparInterno] roda uma vez por
     * processo e área (o que ficou no interno é cache: o espaço só volta se sair). Padrão: apaga a pasta [interno] toda;
     * quem divide a pasta interna com dados que ficam (contas) passa a própria limpeza.
     */
    fun cache(ctx: Context, area: String, interno: File, limparInterno: () -> Unit = { interno.deleteRecursively() }): File =
        escolher(ctx, area, interno, arquivos = false, limparInterno)

    /** Como [cache], mas na pasta `files` do pen drive (o Android não limpa sozinho quando falta espaço nele). */
    fun files(ctx: Context, area: String, interno: File, limparInterno: () -> Unit = { interno.deleteRecursively() }): File =
        escolher(ctx, area, interno, arquivos = true, limparInterno)

    /** Raiz do app no pen drive em uso agora (files), ou null. Barato: a resposta vale [ExternalStoreRules.VALIDADE_MS]. */
    fun pen(ctx: Context): File? = raiz(ctx, arquivos = true)

    private val limpas = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    private fun escolher(ctx: Context, area: String, interno: File, arquivos: Boolean, limparInterno: () -> Unit): File {
        val r = raiz(ctx, arquivos) ?: return interno.apply { mkdirs() }
        val dir = File(r, area)
        if (!dir.isDirectory && !dir.mkdirs()) return interno.apply { mkdirs() }
        if (limpas.add(area)) {
            runCatching(limparInterno).onFailure { Log.w(TAG, "$area: limpar interno falhou: ${it.javaClass.simpleName}") }
            Log.i(TAG, "$area -> pen drive")
        }
        return dir
    }

    private fun raiz(ctx: Context, arquivos: Boolean): File? {
        val agora = SystemClock.elapsedRealtime()
        (if (arquivos) cacheFiles else cache)?.let { (em, f) -> if (agora - em < ExternalStoreRules.VALIDADE_MS) return f }
        val dirs = runCatching {
            (if (arquivos) ctx.getExternalFilesDirs(null) else ctx.externalCacheDirs).filterNotNull()
        }.getOrDefault(emptyList())
        val candidatos = dirs.mapNotNull { d ->
            runCatching {
                ExternalStoreRules.Candidato(d.absolutePath,
                    removivel = Environment.isExternalStorageRemovable(d),
                    montado = Environment.getExternalStorageState(d) == Environment.MEDIA_MOUNTED,
                    livre = d.usableSpace)
            }.getOrNull()
        }
        val f = ExternalStoreRules.melhor(candidatos)?.let { File(it.caminho) }
        if (arquivos) cacheFiles = agora to f else cache = agora to f
        return f
    }

    /** Esquece a escolha (pen drive entrou ou saiu): a próxima chamada olha de novo. */
    fun esquecer() { cache = null; cacheFiles = null }
}

/** A regra pura (teste JVM em ExternalStoreRulesTest). */
object ExternalStoreRules {
    /** Pen drive com menos que isto livre não recebe nada (a gravação de TV precisa do espaço). */
    const val MIN_LIVRE = 512L * 1024 * 1024
    /** Por quanto tempo a escolha vale sem olhar os volumes de novo (logos pedem a pasta a cada imagem). */
    const val VALIDADE_MS = 30_000L

    data class Candidato(val caminho: String, val removivel: Boolean, val montado: Boolean, val livre: Long)

    /** O pen drive (removível, montado, com espaço) que tem mais espaço livre; null = fica no interno. */
    fun melhor(c: List<Candidato>): Candidato? =
        c.filter { it.removivel && it.montado && it.livre >= MIN_LIVRE }.maxByOrNull { it.livre }
}
