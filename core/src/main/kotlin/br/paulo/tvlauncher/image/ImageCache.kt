package br.paulo.tvlauncher.image

import android.graphics.Bitmap
import br.paulo.tvlauncher.Http

/**
 * O carregador de imagem único (refatoração G, 02/12/2026; plano em refatoracao-g/imagens-plano-2026-12-02.md).
 * Antes cada tela tinha o próprio cache, com teto próprio, e os tetos se somavam no mesmo processo (PlayerLogos 20 MB,
 * capas dos canais 4 MB, capas da Mídia da rede 12 MB). Agora há UMA memória por processo ([memory], [MEMORY_BYTES]) e um
 * só caminho de rede ([download]); o disco é o [ImageDisk]. Quem pede continua decidindo o tamanho e a fila.
 *
 * As chaves levam o prefixo de quem pediu ("logo|", "channel|", "network-cover|"): o mesmo endereço pode ser guardado em
 * tamanhos diferentes por telas diferentes.
 */
object ImageCache {
    /** Teto da memória de imagens por processo (o do PlayerLogos, que já era o maior). ~150 pôsteres ou ~1000 logos. */
    const val MEMORY_BYTES = 20L * 1024 * 1024

    private val memory = ImageMemory<Bitmap>(MEMORY_BYTES,
        sizeOf = { b -> runCatching { b.allocationByteCount.toLong() }.getOrDefault(0L) },
        usable = { b -> !b.isRecycled })

    init {
        // Na régua (EXTRAS --es o leveza): quanto a memória única ocupa agora. O dono é a [memory], não o object: o R8
        // tira o campo INSTANCE (os métodos viram estáticos) e o object ficava só na referência FRACA da régua, que o GC
        // limpava; a linha ImageCache sumia da leveza na Sala (Revisão, 02/12/2026; mapping.txt sem INSTANCE).
        ImageLedger.registerCache("ImageCache", memory) { m -> ImageLedger.sizeOf(m.values()) }
    }

    fun get(key: String): Bitmap? = memory.get(key)
    fun put(key: String, bmp: Bitmap) = memory.put(key, bmp)

    /** Memória apertada (LauncherApp.onTrimMemory): esquece as referências, sem reciclar; o disco continua com elas. */
    fun trim() = memory.clear()

    /**
     * O caminho de rede das imagens: o corpo de uma resposta 2xx com até [maxBytes], ou null (outro código, maior que o
     * teto, redirecionamento recusado). Erro de rede sobe como IOException para quem chama anotar. NUNCA na thread da tela.
     */
    fun download(req: Http.Request, maxBytes: Int): ByteArray? = try {
        Http.call(req) { r -> if (r.code !in 200..299 || r.contentLength > maxBytes) null else r.bytes(maxBytes, cut = false) }
    } catch (e: Http.RedirectRefused) { null }
}
