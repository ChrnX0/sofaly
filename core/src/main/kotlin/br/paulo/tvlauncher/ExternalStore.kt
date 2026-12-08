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

    /**
     * Como [files], para o que a pessoa pôs na TV e não se baixa de novo (fotos do descanso): ao passar para o pen
     * drive, os arquivos do interno são MOVIDOS para lá (copia, confere o tamanho, só então apaga o do interno). O que
     * não couber ou falhar fica no interno, e quem lista deve juntar as duas pastas ([juntas]). A cópia roda em segundo
     * plano: enquanto não termina, cada foto está numa das duas pastas (nunca some).
     */
    fun filesMover(ctx: Context, area: String, interno: File): File {
        val dir = escolher(ctx, area, interno, arquivos = true) {}
        // Uma vez por processo e área (e de novo se o pen drive voltar depois de sair): o que sobrou no interno vai.
        if (dir.absolutePath != interno.absolutePath && movidas.add(area + "|" + dir.absolutePath))
            Fundo.rodar("pen-$area") { mover(interno, dir) }   // fotos grandes: nunca na thread de quem pediu a pasta
        return dir
    }

    private val movidas = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** A pasta em uso e, se for o pen drive, também a interna (sobras que não couberam): para listar as duas. */
    fun juntas(dir: File, interno: File): List<File> =
        if (dir.absolutePath == interno.absolutePath) listOf(dir) else listOf(dir, interno)

    /**
     * Move os arquivos de [de] para [para] (sem subpastas; nomes com "." no começo são temporários e ficam). Nome que já
     * existe no destino: com o mesmo tamanho é a mesma foto (apaga a do interno); com outro tamanho, as duas ficam.
     */
    fun mover(de: File, para: File) {
        // Cópia que caiu no meio (processo morto, pen drive tirado): recomeça do zero.
        para.listFiles { f -> f.name.startsWith(".movendo-") }?.forEach { it.delete() }
        val arquivos = de.listFiles { f -> f.isFile && !f.name.startsWith(".") }.orEmpty()
        for (f in arquivos) runCatching {
            val alvo = File(para, f.name)
            if (alvo.exists()) { if (alvo.length() == f.length()) f.delete(); return@runCatching }
            val tmp = File(para, ".movendo-" + f.name)
            f.inputStream().use { i -> java.io.FileOutputStream(tmp).use { o -> i.copyTo(o); o.fd.sync() } }
            if (tmp.length() == f.length() && tmp.renameTo(alvo)) f.delete() else tmp.delete()
        }.onFailure { Log.w(TAG, "mover ${f.name}: ${it.javaClass.simpleName}") }
    }

    /** Raiz do app no pen drive em uso agora (files), ou null. Barato: a resposta vale [ExternalStoreRules.VALIDADE_MS]. */
    fun pen(ctx: Context): File? = raiz(ctx, arquivos = true)

    private val limpas = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    private fun escolher(ctx: Context, area: String, interno: File, arquivos: Boolean, limparInterno: () -> Unit): File {
        val r = raiz(ctx, arquivos) ?: return semPen(area, interno)
        val dir = File(r, area)
        if (!dir.isDirectory && !dir.mkdirs()) return semPen(area, interno)
        if (limpas.add(area)) {
            runCatching(limparInterno).onFailure { Log.w(TAG, "$area: limpar interno falhou: ${it.javaClass.simpleName}") }
            Log.i(TAG, "$area -> pen drive")
        }
        return dir
    }

    /**
     * Sem pen drive: usa o interno e "esquece" que a área já foi limpa/movida. Assim, quando o pen drive volta, o que
     * foi gravado no interno nesse meio tempo é limpo (cache) ou movido (fotos) de novo, sem esperar o app reiniciar
     * (achado no teste da Sala, 30/11/2026: ~7 MB de catálogo ficavam no interno até reiniciar).
     */
    private fun semPen(area: String, interno: File): File {
        limpas.remove(area)
        movidas.removeIf { it.startsWith("$area|") }
        return interno.apply { mkdirs() }
    }

    private fun raiz(ctx: Context, arquivos: Boolean): File? {
        val agora = SystemClock.elapsedRealtime()
        (if (arquivos) cacheFiles else cache)?.let { (em, f) -> if (ClockAge.of(em, agora) < ExternalStoreRules.VALIDADE_MS) return f }
        val dirs = runCatching {
            (if (arquivos) ctx.getExternalFilesDirs(null) else ctx.externalCacheDirs).filterNotNull()
        }.getOrDefault(emptyList())
        val tDirs = SystemClock.elapsedRealtime() - agora
        val candidatos = dirs.mapNotNull { d ->
            runCatching {
                ExternalStoreRules.Candidato(d.absolutePath,
                    removivel = Environment.isExternalStorageRemovable(d),
                    montado = Environment.getExternalStorageState(d) == Environment.MEDIA_MOUNTED,
                    livre = d.usableSpace)
            }.getOrNull()
        }
        val f = ExternalStoreRules.melhor(candidatos)?.let { File(it.caminho) }
        // #1595: olhar os volumes custa na primeira vez do processo (a abertura da TV ao vivo pede a pasta do catálogo).
        Log.i(TAG, "volumes: ${dirs.size} pastas, listar $tDirs ms, total ${SystemClock.elapsedRealtime() - agora} ms")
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
