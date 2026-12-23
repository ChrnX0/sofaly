package br.paulo.tvlauncher.image

import br.paulo.tvlauncher.ClockAge
import br.paulo.tvlauncher.DiskWriteQueue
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
    private const val USED_EVERY_MS = 24 * 60 * 60_000L
    private val written = AtomicInteger()

    /** O que veio: os bytes, o arquivo deles e se vieram do disco (estragado do disco: [Read.file] pode ser apagado). */
    class Read(val bytes: ByteArray, val file: File, val fromDisk: Boolean)

    fun file(dir: File, url: String): File = File(dir, sha1(url))

    /** Capas que chegaram da rede e esperam a vez de ir para o disco (teto de memória: ~80 pôsteres). */
    private val queue = DiskWriteQueue(8L * 1024 * 1024)

    /**
     * Os bytes de [url]: da fila de gravação, do disco ou de [download] (null = não veio). O que veio da rede volta na
     * hora e é gravado depois, por [writes]: o pen drive pode parar por segundos, e a tela não espera por ele.
     */
    fun read(dir: File, url: String, maxBytes: Long, writes: DiskWriteQueue = queue, download: (String) -> ByteArray?): Read? {
        val arquivo = file(dir, url)
        writes.pending(arquivo)?.let { return Read(it, arquivo, false) }
        // Sem conferir exists() antes (caça 02/12/2026): a poda de outra thread ou processo podia apagar o arquivo entre
        // as duas coisas, e o readBytes lançava. Arquivo que sumiu = não estava no disco: baixa de novo.
        DiskWriteQueue.reading { runCatching { arquivo.readBytes() }.getOrNull() }?.let {
            // O "último uso" da poda. Uma vez por dia basta: gravar a data a cada leitura também ocupa o pen drive.
            if (ClockAge.of(arquivo.lastModified()) > USED_EVERY_MS) arquivo.setLastModified(System.currentTimeMillis())
            return Read(it, arquivo, true)
        }
        val bytes = download(url) ?: return null
        writes.put(arquivo, bytes) { alvo, b -> write(dir, alvo, b, maxBytes) }
        return Read(bytes, arquivo, false)
    }

    /**
     * Grava num temporário de nome único e renomeia: a HOME e o processo do player escrevem na mesma pasta, e com nome
     * fixo um truncava o do outro e o rename publicava um arquivo cortado. A cada [PRUNE_EVERY] gravações, poda até
     * [maxBytes] (o Android só limpa cache de app quando o aparelho já está sem espaço).
     */
    private fun write(dir: File, arquivo: File, bytes: ByteArray, maxBytes: Long) {
        dir.mkdirs()
        val tmp = File.createTempFile(arquivo.name, ".tmp", dir)
        var ok = false
        try { tmp.writeBytes(bytes); ok = tmp.renameTo(arquivo) } finally { if (!ok) tmp.delete() }
        if (written.incrementAndGet() % PRUNE_EVERY == 1) prune(dir, maxBytes)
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
