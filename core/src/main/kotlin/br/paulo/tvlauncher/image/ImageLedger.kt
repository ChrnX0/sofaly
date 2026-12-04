package br.paulo.tvlauncher.image

import android.graphics.Bitmap
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableContainer
import android.graphics.drawable.DrawableWrapper
import android.graphics.drawable.LayerDrawable
import androidx.annotation.VisibleForTesting
import java.lang.ref.WeakReference
import java.util.IdentityHashMap
import org.json.JSONArray
import org.json.JSONObject

/**
 * Livro das imagens (refatoração G, 27/11/2026): cada bitmap que o app cria passa por [Images], que anota aqui de onde
 * ele veio. Guarda só uma referência FRACA (não segura a imagem na memória); a conta mostra o que ainda está vivo.
 * Custo: um objeto pequeno por imagem criada; a lista se limpa sozinha quando dobra de tamanho.
 */
object ImageLedger {
    private class Item(val origin: String, bmp: Bitmap) { val ref = WeakReference(bmp) }

    private val items = ArrayList<Item>()
    private var limit = 256

    fun track(origin: String, bmp: Bitmap?): Bitmap? {
        if (bmp != null) synchronized(items) {
            if (items.size >= limit) {
                // Também tira as repetidas (02/12/2026): o ícone do sistema vem do cache de recursos do Android, o MESMO
                // bitmap a cada loadIcon; sem isto a lista crescia a cada volta à HOME com bitmaps que nunca morrem.
                prune(items) { it.ref.get()?.takeIf { b -> !b.isRecycled } }
                limit = maxOf(256, items.size * 2)
            }
            items.add(Item(origin, bmp))
        }
        return bmp
    }

    /**
     * Tira de [list] o que já morreu ([target] null) e as repetições do mesmo objeto (fica a PRIMEIRA anotação, a mesma
     * que [live] mostra). Puro sobre a lista: ImageLedgerTest.
     */
    @VisibleForTesting
    internal fun <T> prune(list: MutableList<T>, target: (T) -> Any?) {
        val seen = IdentityHashMap<Any, Boolean>()
        list.removeAll { val t = target(it); t == null || seen.put(t, true) != null }
    }

    /**
     * Ícones e banners que vêm prontos do sistema (PackageManager) também ocupam memória nossa: anota o bitmap deles.
     * Ícone adaptável e em camadas: anota o bitmap de cada camada (vetor não tem bitmap e não conta). Não muda o Drawable.
     */
    fun <D : Drawable?> trackDrawable(origin: String, d: D): D {
        when (d) {
            is BitmapDrawable -> d.bitmap?.let { track(origin, it) }
            is AdaptiveIconDrawable -> { trackDrawable(origin, d.background); trackDrawable(origin, d.foreground) }
            is LayerDrawable -> for (i in 0 until d.numberOfLayers) trackDrawable(origin, d.getDrawable(i))
            is DrawableWrapper -> trackDrawable(origin, d.drawable)       // InsetDrawable, ScaleDrawable... (ícone com margem)
            is DrawableContainer -> trackDrawable(origin, d.current)      // StateListDrawable e afins: o estado que aparece
        }
        return d
    }

    /** Os bitmaps vivos agora (cada um uma vez só, mesmo anotado duas vezes). */
    fun live(): List<ImageTally.Entry> = synchronized(items) {
        val seen = IdentityHashMap<Bitmap, Boolean>()
        items.mapNotNull { item ->
            val b = item.ref.get()?.takeIf { !it.isRecycled } ?: return@mapNotNull null
            if (seen.put(b, true) != null) return@mapNotNull null
            // HARDWARE (04/12/2026): vive só na placa de vídeo, não na memória do app; à parte no relatório para não somar
            // com o que pesa no PSS.
            val origem = if (b.config == Bitmap.Config.HARDWARE) item.origin + " (gpu)" else item.origin
            ImageTally.Entry(origem, b.width, b.height, runCatching { b.allocationByteCount.toLong() }.getOrDefault(0L))
        }
    }

    // ---------------------------------------------------------------- caches de fora (etapa 5, 02/12/2026)

    /** Tamanho de um cache de imagens: quantos bitmaps diferentes e quantos bytes. */
    data class CacheSize(val count: Int, val bytes: Long)

    private class Cache<T : Any>(owner: T, private val measure: (T) -> CacheSize) {
        val ref = WeakReference(owner)
        fun size(): CacheSize? = ref.get()?.let(measure)
    }

    private val caches = LinkedHashMap<String, Cache<*>>()

    /**
     * Um cache que mora fora daqui (ex. MainActivity.capas, no :app, que o :system da régua não enxerga) entra no
     * relatório com o nome [name]. O dono ([owner]) fica numa referência FRACA: registrar não prende a tela. [measure]
     * recebe o dono e NÃO deve capturá-lo (use o parâmetro). Registrar o mesmo nome de novo troca (tela recriada).
     * [measure] roda fora da thread da tela (a régua): o mapa medido tem de aguentar leitura de outra thread.
     */
    fun <T : Any> registerCache(name: String, owner: T, measure: (T) -> CacheSize) {
        synchronized(caches) { caches[name] = Cache(owner, measure) }
    }

    /** Tira [name], só se ainda for de [owner] (a tela velha, ao morrer, não apaga o registro da nova). */
    fun unregisterCache(name: String, owner: Any) {
        synchronized(caches) { if (caches[name]?.ref?.get() === owner) caches.remove(name) }
    }

    /** O tamanho de cada cache registrado cujo dono ainda vive (os mortos saem da lista); a medida que falhar fica de fora. */
    fun cacheSizes(): List<Pair<String, CacheSize>> {
        val todos = synchronized(caches) {
            caches.entries.removeAll { it.value.ref.get() == null }
            caches.entries.map { it.key to it.value }
        }
        return todos.mapNotNull { (nome, c) -> runCatching { c.size() }.getOrNull()?.let { nome to it } }
    }

    /**
     * Mede os valores de um mapa de imagens: Bitmap, Drawable (camadas também) e pares (ex. `Pair<Bitmap?, IntArray>`).
     * Cada bitmap conta uma vez (dois valores com o mesmo bitmap não somam dobrado); reciclado não conta.
     */
    fun sizeOf(values: Iterable<Any?>): CacheSize {
        val seen = IdentityHashMap<Bitmap, Boolean>()
        var bytes = 0L
        fun visit(v: Any?) {
            when (v) {
                is Bitmap -> if (!v.isRecycled && seen.put(v, true) == null) bytes += runCatching { v.allocationByteCount.toLong() }.getOrDefault(0L)
                is BitmapDrawable -> visit(v.bitmap)
                is AdaptiveIconDrawable -> { visit(v.background); visit(v.foreground) }
                is LayerDrawable -> for (i in 0 until v.numberOfLayers) visit(v.getDrawable(i))
                is DrawableWrapper -> visit(v.drawable)
                is DrawableContainer -> visit(v.current)
                is Pair<*, *> -> { visit(v.first); visit(v.second) }
            }
        }
        for (v in values) visit(v)
        return CacheSize(seen.size, bytes)
    }

    /** Para a régua (`EXTRAS --es o leveza`, campo "imagens"): total e as linhas por origem. */
    fun json(): JSONObject {
        val lines = ImageTally.group(live())
        val arr = JSONArray()
        for (l in lines) arr.put(JSONObject().put("origem", l.origin).put("qtd", l.count).put("mb", ImageTally.mb(l.bytes))
            .put("maior", "${l.largestWidth}x${l.largestHeight}"))
        // Caches da HOME por mapa (etapa 5): um bitmap pode estar em dois mapas (bannersTodos reaproveita a capa) e já
        // aparece em "porOrigem"; aqui é quanto cada mapa segura, não uma parte a somar ao total.
        val cs = JSONArray()
        for ((nome, s) in cacheSizes()) cs.put(JSONObject().put("name", nome).put("count", s.count).put("mb", ImageTally.mb(s.bytes)))
        return JSONObject().put("totalMb", ImageTally.mb(lines.sumOf { it.bytes })).put("qtd", lines.sumOf { it.count })
            .put("nativoMb", ImageTally.mb(android.os.Debug.getNativeHeapAllocatedSize())).put("porOrigem", arr)
            .put("caches", cs)
    }
}
