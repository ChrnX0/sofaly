package br.paulo.tvlauncher.image

import java.io.File
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger

/**
 * O disco das imagens baixadas (refatoração G, 02/12/2026; era o do PlayerLogos). Puro (ImageDiskTest): só arquivos.
 * Cada endereço vira um arquivo com o SHA-1 dele como nome; a data do arquivo é o "último uso" e a poda apaga primeiro o
 * que ninguém abre há mais tempo, até caber no teto.
 */
object ImageDisk {
    private const val PRUNE_EVERY = 40
    private val written = AtomicInteger()

    /** O que veio: os bytes, o arquivo deles e se vieram do disco (estragado do disco: [Read.file] pode ser apagado). */
    class Read(val bytes: ByteArray, val file: File, val fromDisk: Boolean)

    fun file(dir: File, url: String): File = File(dir, sha1(url))

    /**
     * Os bytes de [url]: do disco, se já estão lá, ou de [download] (null = não veio), gravados para a próxima vez.
     * Grava num temporário de nome único e renomeia: a HOME e o processo do player escrevem na mesma pasta, e com nome
     * fixo um truncava o do outro e o rename publicava um arquivo cortado. A cada [PRUNE_EVERY] gravações, poda até
     * [maxBytes] (o Android só limpa cache de app quando o aparelho já está sem espaço).
     */
    fun read(dir: File, url: String, maxBytes: Long, download: (String) -> ByteArray?): Read? {
        val arquivo = file(dir, url)
        // Sem conferir exists() antes (caça 02/12/2026): a poda de outra thread ou processo podia apagar o arquivo entre
        // as duas coisas, e o readBytes lançava. Arquivo que sumiu = não estava no disco: baixa de novo.
        runCatching { arquivo.readBytes() }.getOrNull()?.let {
            arquivo.setLastModified(System.currentTimeMillis())   // lido agora: vira o "último uso"
            return Read(it, arquivo, true)
        }
        val bytes = download(url) ?: return null
        runCatching {
            dir.mkdirs()
            val tmp = File.createTempFile(arquivo.name, ".tmp", dir)
            try { tmp.writeBytes(bytes); tmp.renameTo(arquivo) } finally { tmp.delete() }
            if (written.incrementAndGet() % PRUNE_EVERY == 1) prune(dir, maxBytes)
        }
        return Read(bytes, arquivo, false)
    }

    fun prune(dir: File, maxBytes: Long) {
        val arquivos = dir.listFiles { f -> f.isFile && !f.name.endsWith(".tmp") }.orEmpty()
        for (i in DiskCachePrune.toDelete(arquivos.map { it.length() to it.lastModified() }, maxBytes)) arquivos[i].delete()
    }

    private fun sha1(s: String): String =
        MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
}

/** Puro (PlayerLogosPodaTest): índices a apagar, do uso mais antigo para o mais novo, até caber em [max]. */
object DiskCachePrune {
    fun toDelete(itens: List<Pair<Long, Long>>, max: Long): List<Int> {
        var total = itens.sumOf { it.first }
        if (total <= max) return emptyList()
        val r = ArrayList<Int>()
        for (i in itens.indices.sortedBy { itens[it].second }) {
            if (total <= max) break
            r += i; total -= itens[i].first
        }
        return r
    }
}
