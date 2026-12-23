package br.paulo.tvlauncher.player

import br.paulo.tvlauncher.ClockAge
import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.ImageView
import br.paulo.tvlauncher.Config
import br.paulo.tvlauncher.Http
import br.paulo.tvlauncher.cast.CastCompat
import br.paulo.tvlauncher.network.HomeLan
import java.io.File
import br.paulo.tvlauncher.image.ImageCache
import br.paulo.tvlauncher.image.ImageDisk
import br.paulo.tvlauncher.image.Images
import br.paulo.tvlauncher.image.SampleSize
import br.paulo.tvlauncher.home.CapaCartao
import br.paulo.tvlauncher.home.PincelArredondado

/**
 * Player universal, lista completa (06/11/2026): os logotipos dos canais (tvg-logo / stream_icon).
 *
 * Feito à mão em vez de uma biblioteca (Glide, Coil): ~1 MB de APK por três coisas que já temos. A memória, o disco
 * (logos/, com poda) e o caminho de rede são os do carregador único ([ImageCache], [ImageDisk]; refatoração G,
 * 02/12/2026); aqui ficam a fila de 3 downloads, a espera junto e o tamanho de cada pedido. A imagem é reduzida ao tamanho do card ANTES de ir para a memória (inSampleSize): um PNG de 1000 px
 * viraria 4 MB por logo.
 *
 * Só na thread da tela: carregar(). Download e decodificação rodam no grupo de 3 threads.
 */
object PlayerLogos {
    private const val MAX_BYTES = 2L * 1024 * 1024   // logo/pôster maior que 2 MB não vale baixar
    private const val LADO_PX = 160                   // maior lado guardado (o maior card usa ~120 px na TV 1080p)

    private val tela = Handler(Looper.getMainLooper())
    // 3 downloads ao mesmo tempo, e a fila é uma PILHA (13/11/2026): ao rolar a grade, o pôster que acabou de aparecer
    // vem antes dos que já passaram. Antes era FIFO, e rolando 20 linhas a tela esperava os ~100 pôsteres do caminho.
    private val trabalho = java.util.concurrent.ThreadPoolExecutor(3, 3, 30, java.util.concurrent.TimeUnit.SECONDS,
        object : java.util.concurrent.LinkedBlockingDeque<Runnable>() {
            override fun offer(e: Runnable): Boolean = offerFirst(e)
        })

    // Quem espera cada imagem que está a caminho (só na thread da tela). Dois cards com o mesmo pôster (o filme dublado e
    // o legendado) baixavam duas vezes; agora o segundo entra na fila de espera do primeiro.
    private val esperando = HashMap<String, MutableList<ImageView>>()
    // Quantas Views ainda querem cada imagem a caminho. Uma View reaproveitada para outro filme (rolagem) deixa de querer a
    // anterior; se ninguém mais quer quando chega a vez dela na fila, nem baixa. Lido nas threads de download.
    private val querem = java.util.concurrent.ConcurrentHashMap<String, Int>()
    private val pedidoDaView = java.util.WeakHashMap<ImageView, String>()

    // O que esta fila pôs em cada View. A tag não serve para isso: há tela que a escreve antes de pedir (a arte do podcast).
    private class Mostrada(val url: String, val bmp: java.lang.ref.WeakReference<Bitmap>)
    private val mostradas = java.util.WeakHashMap<ImageView, Mostrada>()

    private fun mostrar(alvo: ImageView, url: String, bmp: Bitmap) {
        alvo.setImageBitmap(bmp)
        mostradas[alvo] = Mostrada(url, java.lang.ref.WeakReference(bmp))
    }

    /** A View mostra agora a imagem de [url], posta por aqui? (Outra imagem posta por cima, ou nenhuma: não.) */
    private fun jaMostra(alvo: ImageView, url: String): Boolean {
        val m = mostradas[alvo] ?: return false
        val atual = (alvo.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap ?: return false
        return m.url == url && m.bmp.get() === atual
    }

    private fun largar(alvo: ImageView) {
        val antigo = pedidoDaView.remove(alvo) ?: return
        esperando[antigo]?.remove(alvo)
        querem.computeIfPresent(antigo) { _, n -> if (n <= 1) null else n - 1 }
    }
    // Endereço que deu erro -> quando (relógio desde o boot). Antes era "nunca mais nesta sessão": um único tropeço da
    // rede (Wi-Fi caiu, servidor lento) deixava o logo em branco até o processo morrer. Agora tenta de novo em 5 min.
    private val falhou = HashMap<String, Long>()

    private fun pular(url: String) = TentativaLogo.pular(falhou[url], SystemClock.elapsedRealtime())

    /** A chave na memória única: o mesmo endereço pode ser logo pequeno e pôster grande. */
    private fun chave(lado: Int, url: String) = "logo|$lado|$url"

    /**
     * Mostra o logo em `alvo`. A View de uma linha de lista é reaproveitada para outro canal enquanto o download corre:
     * por isso a URL vai na tag, e o resultado só é posto se a tag ainda for a mesma.
     */
    fun carregar(ctx: Context, url: String, alvo: ImageView, lado: Int = LADO_PX) {
        largar(alvo)   // esta View não espera mais a imagem de antes (foi reaproveitada)
        // A mesma imagem que a View já mostra fica até a nova chegar (23/12/2026). A grade refaz os cards sem trocar o filme
        // (6 a 8 s depois de abrir Filmes, ao juntar as versões) e, com o card num tamanho um pouco diferente do 1º, a capa
        // assada é outra: apagar antes deixava até 9 das 10 capas em branco por quase 1 s (fotografado na Sala).
        if (!jaMostra(alvo, url)) alvo.setImageDrawable(null)
        alvo.tag = url
        if (url.isEmpty() || !M3u.urlAceita(url) || pular(url)) return
        // Capa assada (padrão desde 10/12/2026; capa_pincel volta ao pincel): o pôster vem assado no tamanho do card, com os cantos (CapaCartao), e fica no
        // cache com esse tamanho na chave.
        val assar = if (lado > LADO_PX && alvo is CapaCartao && PlayerDrawDebug.capaAssada)
            CapaCartao.tamanhoParaAssar(alvo)?.let { Triple(it.first, it.second, alvo.raioPx) } else null
        val k = chave(lado, url) + (assar?.let { "|assada|${it.first}x${it.second}|${it.third}" } ?: "")
        ImageCache.get(k)?.let { mostrar(alvo, url, it); return }
        pedidoDaView[alvo] = k
        querem.merge(k, 1, Int::plus)
        esperando[k]?.let { it += alvo; return }   // já está a caminho: só espera junto
        esperando[k] = mutableListOf(alvo)
        trabalho.execute {
            val dir = pastaLogos(ctx)   // na fila, não na tela: olhar o pen drive é disco
            // Ninguém mais quer (rolou para longe antes da vez dela): não baixa. Quem voltar a precisar pede de novo.
            // Lido UMA vez: lendo de novo, uma View que voltou a pedir no meio virava "falhou" sem ter baixado (5 min em branco).
            val pulou = (querem[k] ?: 0) <= 0
            val cru = if (pulou) null else runCatching { obter(dir, url, lado) }.getOrNull()
            val lido = if (cru != null && assar != null)
                runCatching { PincelArredondado.assarCentroCortado("player/PlayerLogos", cru, assar.first, assar.second, assar.third) }
                    .getOrNull()?.also { cru.recycle() } ?: cru
            else cru
            // A/B capa_na_placa (PlayerDrawDebug, 10/12/2026): só pôster (lado > LADO_PX). A cópia HARDWARE sobe para a placa
            // de vídeo aqui, na fila de fundo, e não na RenderThread no 1º quadro em que o pôster aparece na rolagem.
            // O pôster só é desenhado pelo ImageView (canvas da placa); ninguém lê os pixels dele.
            val bmp = if (lido != null && lado > LADO_PX && PlayerDrawDebug.tem(PlayerDrawDebug.CAPA_NA_PLACA))
                runCatching { Images.copy("player/PlayerLogos", lido, Bitmap.Config.HARDWARE, false) }.getOrNull()?.also { lido.recycle() } ?: lido
            else lido
            val desistiu = pulou
            tela.post {
                val alvos = esperando.remove(k).orEmpty()
                querem.remove(k)
                alvos.forEach { if (pedidoDaView[it] == k) pedidoDaView.remove(it) }
                if (desistiu) {
                    // Alguém voltou a querer depois que a fila desistiu: pede de novo para essas Views.
                    alvos.forEach { if (it.tag == url) carregar(ctx, url, it, lado) }
                    return@post
                }
                if (bmp == null) { falhou[url] = SystemClock.elapsedRealtime(); return@post }
                falhou -= url
                ImageCache.put(k, bmp)
                alvos.forEach { if (it.tag == url) mostrar(it, url, bmp) }
            }
        }
    }

    private val pedidos = HashSet<String>()   // downloads em andamento para quem desenha direto no Canvas

    /**
     * Para quem desenha no Canvas (o guia em grade): devolve o logo se já estiver na memória; senão pede e chama
     * `aoChegar` quando chegar (a View então se redesenha). Nunca bloqueia.
     */
    fun emMemoria(ctx: Context, url: String, aoChegar: () -> Unit): Bitmap? {
        if (url.isEmpty() || !M3u.urlAceita(url) || pular(url)) return null
        ImageCache.get(chave(LADO_PX, url))?.let { return it }
        if (!pedidos.add(url)) return null
        trabalho.execute {
            val bmp = runCatching { obter(pastaLogos(ctx), url, LADO_PX) }.getOrNull()
            tela.post {
                pedidos -= url
                if (bmp == null) falhou[url] = SystemClock.elapsedRealtime() else { falhou -= url; ImageCache.put(chave(LADO_PX, url), bmp); aoChegar() }
            }
        }
        return null
    }

    /**
     * Para a capa dos cards da HOME (CapaAtalho): baixa (ou lê do disco) e devolve na hora. NUNCA na thread da tela (rede).
     * [opaco] = pôster (RGB_565, metade da memória); logo pode ter fundo transparente, então vai em ARGB.
     */
    fun bitmapAgora(ctx: Context, url: String, lado: Int, opaco: Boolean): Bitmap? {
        if (url.isEmpty() || !M3u.urlAceita(url)) return null
        return runCatching { obter(pastaLogos(ctx), url, lado, opaco) }.getOrNull()
    }

    /** Logos e pôsteres: cache, vai para o pen drive quando há um (ExternalStore). */
    private fun pastaLogos(ctx: Context) = br.paulo.tvlauncher.ExternalStore.cache(ctx, "logos", File(ctx.cacheDir, "logos"))

    private fun obter(dir: File, url: String, lado: Int, opaco: Boolean = lado > LADO_PX): Bitmap? {
        val lido = ImageDisk.read(dir, url, MAX_DISCO_BYTES) { baixar(it) } ?: return null
        // Do disco e não abre: estava estragado (ficava em branco para sempre). Apaga para baixar de novo.
        return decodificar(lido.bytes, lado, opaco).also { if (it == null && lido.fromDisk) lido.file.delete() }
    }

    /**
     * Teto do cache de logos e pôsteres no disco (caça 02/12/2026, ângulo disco cheio). Nada apagava esta pasta: cada
     * pôster aberto em Filmes e Séries ficava para sempre e, com catálogo IPTV grande, ela passava de centenas de MB.
     */
    const val MAX_DISCO_BYTES = 64L * 1024 * 1024

    private fun decodificar(bytes: ByteArray, lado: Int, opaco: Boolean): Bitmap? {
        // Pôster não tem transparência: RGB_565 gasta metade da memória. Logo pode ter (fundo transparente): ARGB.
        val b = Images.decodeSized("player/PlayerLogos", bytes, SampleSize.Mode.ANY_SIDE_HALF, lado,
            config = if (opaco) Bitmap.Config.RGB_565 else null) { w, h -> w > 0 && h > 0 } ?: return null
        return reduzir(b, lado)
    }

    /**
     * Do tamanho pedido, não maior (13/11/2026). A amostragem em potência de 2 deixava o pôster com até 2x o lado pedido
     * (um 1000x1500 virava 500x750 para um card de ~216x360 px): o quádruplo de memória (cabiam ~27 pôsteres nos 20 MB
     * em vez de ~130, e voltar na grade decodificava tudo de novo) e a GPU encolhendo uma textura grande a cada quadro.
     */
    internal fun reduzir(b: Bitmap, lado: Int): Bitmap {
        val maior = maxOf(b.width, b.height)
        if (maior <= lado * 11 / 10) return b   // até 10% maior: não vale a cópia
        val esc = lado.toFloat() / maior
        val r = Images.scaled("player/PlayerLogos", b, maxOf(1, (b.width * esc).toInt()), maxOf(1, (b.height * esc).toInt()), true)
        if (r !== b) b.recycle()
        return r
    }

    /**
     * Baixa seguindo até 4 redirecionamentos (de http para https o HttpURLConnection não segue sozinho), cada destino
     * conferido por [M3u.urlAceita] antes de ser pedido. TLS padrão. null: recusado, outro código ou maior que 2 MB.
     */
    private fun baixar(endereco: String): ByteArray? {
        if (!urlSegura(endereco)) return null
        return ImageCache.download(Http.Request(endereco, connectMs = 8_000, readMs = 10_000, userAgent = "TvLauncher-Player/1.0",
            redirects = Http.Redirects.Checked(4) { urlSegura(it) }), MAX_BYTES.toInt())
    }

    /**
     * Segurança (04/12/2026): o endereço do logo vem da lista, então uma lista maliciosa não pode mandar a TV a si mesma
     * (127.x, o painel pelo IP da TV) nem a 169.254.x. Servidor de capas na rede de casa (Plex, Jellyfin) segue permitido.
     */
    fun urlSegura(url: String): Boolean {
        if (!M3u.urlAceita(url)) return false
        val l = url.trim().lowercase()
        if (CastCompat.isLoopbackOrLinkLocal(l)) return false
        val host = CastCompat.hostOf(l) ?: return false
        return host !in HomeLan.ips()
    }
}

/** Regra de nova tentativa dos logos, à parte (sem Android) para o teste JVM: falhou há menos de 5 min = não tenta. */
object TentativaLogo {
    const val ESPERA_MS = 5 * 60_000L
    fun pular(falhaEm: Long?, agora: Long): Boolean = falhaEm != null && ClockAge.of(falhaEm, agora) < ESPERA_MS
}
