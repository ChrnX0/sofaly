package br.paulo.tvlauncher.image

import java.lang.ref.WeakReference

/**
 * A memória de imagens, medida em bytes e com a mais antiga saindo primeiro (LRU). Puro (ImageMemoryTest): o tipo do
 * valor é livre, o [ImageCache] usa Bitmap.
 *
 * Além do teto, guarda uma referência FRACA de cada imagem posta (refatoração G, 02/12/2026; a ideia veio do #1041 nas
 * capas dos canais). Uma imagem que saiu do teto mas ainda está desenhada numa tela continua viva: pedida de novo, volta
 * para a memória em vez de ser decodificada outra vez (antes a mesma capa ficava duas vezes na RAM).
 *
 * Thread-safe: as filas de download põem, a thread da tela lê.
 */
class ImageMemory<V : Any>(
    val maxBytes: Long,
    private val sizeOf: (V) -> Long,
    private val usable: (V) -> Boolean = { true },
    private val aliveMax: Int = 200,
) {
    // O tamanho é anotado na entrada: medir de novo na saída daria 0 para um bitmap já reciclado e a conta desandava.
    private class Entry<V>(val value: V, val size: Long)

    private val map = LinkedHashMap<String, Entry<V>>(16, 0.75f, true)   // accessOrder: ler conta como uso
    private val alive = HashMap<String, WeakReference<V>>()
    private var bytes = 0L

    @Synchronized fun get(key: String): V? {
        map[key]?.let { e -> if (usable(e.value)) return e.value; drop(key) }
        val vivo = alive[key]?.get()?.takeIf(usable) ?: return null
        keep(key, vivo)
        return vivo
    }

    @Synchronized fun put(key: String, value: V) {
        keep(key, value)
        if (alive.size >= aliveMax) alive.entries.removeAll { it.value.get() == null }   // as que já morreram
        alive[key] = WeakReference(value)
    }

    /** Esquece tudo o que está no teto (sem reciclar: o que está na tela continua desenhando e volta pela ref. fraca). */
    @Synchronized fun clear() { map.clear(); bytes = 0 }

    @Synchronized fun bytes(): Long = bytes
    @Synchronized fun count(): Int = map.size
    @Synchronized fun values(): List<V> = map.values.map { it.value }

    private fun keep(key: String, value: V) {
        drop(key)
        val s = sizeOf(value).coerceAtLeast(0)
        map[key] = Entry(value, s)
        bytes += s
        val it = map.entries.iterator()
        while (bytes > maxBytes && it.hasNext()) { bytes -= it.next().value.size; it.remove() }
    }

    private fun drop(key: String) { map.remove(key)?.let { bytes -= it.size } }
}
