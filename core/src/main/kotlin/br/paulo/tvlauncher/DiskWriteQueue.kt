package br.paulo.tvlauncher

import br.paulo.tvlauncher.observer.ErrosTratados
import java.io.File

/**
 * Gravação de cache que nunca segura quem está lendo para a tela (23/12/2026).
 *
 * Porquê: o cache mora no pen drive ([ExternalStore]), que o Android monta em FAT com `dirsync`: criar, renomear e apagar
 * esperam a gravação física. Medido na Sala: 170 a 500 ms por arquivo e, numa rajada, mais de 10 s parado. As capas eram
 * gravadas pelas mesmas 3 threads que leem as capas: rolar uma categoria nova deixava a tela em branco por 8 a 20 s.
 * Para quê: o que chegou da rede aparece na hora, e o pen drive trabalha quando a tela está quieta.
 * Como: o que chegou espera aqui na memória (quem pedir de novo recebe daqui, [pending]) e uma única tarefa grava, um
 * arquivo por vez, só depois de [quietMs] sem nenhuma leitura de tela ([reading]), de qualquer fila.
 *
 * Só para cache, que se baixa de novo: passou de [maxBytes], sai o mais antigo sem gravar; falhou, não tenta em laço; e o
 * processo pode morrer com a fila cheia. Nada disso tira a imagem da tela. O que não pode se perder não usa esta fila.
 */
class DiskWriteQueue(
    private val maxBytes: Long,
    private val quietMs: Long = QUIET_MS,
    private val launch: (() -> Unit) -> Unit = { Fundo.rodar("gravar-cache", it) },
) {
    private class Item(val bytes: ByteArray, val write: (File, ByteArray) -> Unit)

    private val items = LinkedHashMap<File, Item>()
    private var size = 0L
    private var running = false

    /** O que ainda não foi gravado em [file] (null = nada esperando). */
    @Synchronized fun pending(file: File): ByteArray? = items[file]?.bytes

    @Synchronized fun pendingBytes(): Long = size

    /** Guarda [bytes] para gravar depois com [write]. Não espera o disco. */
    fun put(file: File, bytes: ByteArray, write: (File, ByteArray) -> Unit) {
        val start = synchronized(this) {
            remove(file)
            items[file] = Item(bytes, write)
            size += bytes.size
            while (size > maxBytes && items.size > 1) remove(items.keys.first())   // o recém-chegado sempre fica
            !running.also { running = true }
        }
        if (start) launch(::drain)
    }

    private fun drain() {
        while (true) {
            waitQuiet()
            val (file, item) = synchronized(this) {
                items.entries.firstOrNull()?.toPair() ?: run { running = false; return }
            }
            // Falhou (disco cheio, pen drive tirado): fica sem cache deste arquivo, e na próxima vez ele é baixado de novo.
            runCatching { item.write(file, item.bytes) }.onFailure { ErrosTratados.anotar("gravar-cache", it) }
            // Só sai da memória depois de gravado: no meio, quem pede ainda acha. Se chegou outro no lugar, esse fica.
            synchronized(this) { if (items[file] === item) remove(file) }
        }
    }

    private fun waitQuiet() {
        while (true) {
            val left = if (readers.get() > 0) quietMs else quietMs - (now() - lastRead)
            if (left <= 0) return
            Thread.sleep(left)
        }
    }

    private fun remove(file: File) { items.remove(file)?.let { size -= it.bytes.size } }

    companion object {
        /** Mais que o intervalo entre dois passos do controle: segurando a tecla, nada é gravado. */
        const val QUIET_MS = 1_500L

        private val readers = java.util.concurrent.atomic.AtomicInteger()
        @Volatile private var lastRead = now() - QUIET_MS
        private fun now() = System.nanoTime() / 1_000_000

        /** Leitura do disco que a tela está esperando: as gravações dão a vez a ela. Só o disco, não o download. */
        fun <T> reading(block: () -> T): T {
            readers.incrementAndGet()
            try { return block() } finally { lastRead = now(); readers.decrementAndGet() }
        }
    }
}
