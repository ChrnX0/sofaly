package br.paulo.tvlauncher.home

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.media.tv.TvContract
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.Http
import br.paulo.tvlauncher.settings.Extras
import br.paulo.tvlauncher.image.ImageCache
import br.paulo.tvlauncher.image.Images
import br.paulo.tvlauncher.image.SampleSize

/**
 * Cartões dos apps na cruz (21/11/2026, itens 3 e 4 do plano para passar o Projectivy).
 *
 * Porquê: YouTube, Prime Video, Max e Play Filmes publicam fileiras (canais de prévia do Android TV) com capas; o
 * Projectivy mostra essas fileiras e a Sofaly não mostrava nada. Verificado na Sala em 21/11: com READ_TV_LISTINGS
 * (o Device Owner concede) lemos 10 fileiras e 43 cartões com capa.
 * Para quê: o Paulo quer ver as duas propostas funcionando antes de escolher, então as duas existem e se trocam no Ajuste
 * fino: [Mode.COLUMN] (proposta A: cartões na coluna do mundo do app, depois dos apps; na barra única entram sempre, até [MAX_NA_BARRA]) e
 * [Mode.SHOWCASE] (proposta B: a vitrine do app escolhido aparece no alto à direita, AppShowcase).
 * Como: [ler] fora da tela (uma consulta a cada volta para a HOME); capas pequenas em cache ([capa]); OK abre o
 * INTENT_URI que o próprio app gravou no cartão ([abrir]), e sem ele, o app.
 */
object AppChannels {
    const val KEY_MODE = "app_rows"
    /** Gravado pelo número (ordinal): OFF fica na lista só para ler valores antigos. */
    enum class Mode { OFF, COLUMN, SHOWCASE }
    // Padrão sem vitrine (21/11, Paulo viu a vitrine na Sala: "poluiu").
    // Caça de 02/12/2026 (ângulo primeira instalação): desde a barra única (#862) os cartões entram SEMPRE no fim do
    // mundo do app, então "Desligado" não desligava nada, e era o padrão: o Ajuste fino dizia "Desligado" com os
    // cartões na tela. O OFF gravado passa a valer "na coluna" (o que a tela já mostrava) e o Ajuste fino só oferece
    // as duas escolhas que mudam algo.
    val CHOICES = listOf(Mode.COLUMN, Mode.SHOWCASE)
    fun mode(ctx: Context) = fromStored(Extras.numero(ctx, KEY_MODE, Mode.COLUMN.ordinal))
    /** Puro (AppChannelsTest): número gravado -> escolha que vale hoje. */
    fun fromStored(n: Int): Mode = Mode.entries.getOrNull(n)?.takeIf { it in CHOICES } ?: Mode.COLUMN

    const val MAX_VITRINE = 3
    /** Cards de conteúdo no fim de cada mundo da barra única (24/11/2026). */
    const val MAX_NA_BARRA = 10

    class Card(val id: Long, val pacote: String, val canal: String, val titulo: String, val detalhe: String, val poster: String?, val intent: String?)

    /** Os cartões publicados pelos outros apps (nunca os nossos), na ordem do provedor. Vazio sem a permissão. */
    fun ler(ctx: Context, max: Int = 200): List<Card> = runCatching {
        val canais = HashMap<Long, String>()
        ctx.contentResolver.query(TvContract.Channels.CONTENT_URI,
            arrayOf(TvContract.Channels._ID, TvContract.Channels.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            while (c.moveToNext()) canais[c.getLong(0)] = c.getString(1) ?: ""
        }
        val l = ArrayList<Card>()
        ctx.contentResolver.query(TvContract.PreviewPrograms.CONTENT_URI, arrayOf(
            TvContract.PreviewPrograms._ID, TvContract.PreviewPrograms.COLUMN_PACKAGE_NAME, TvContract.PreviewPrograms.COLUMN_CHANNEL_ID,
            TvContract.PreviewPrograms.COLUMN_TITLE, TvContract.PreviewPrograms.COLUMN_EPISODE_TITLE,
            TvContract.PreviewPrograms.COLUMN_SHORT_DESCRIPTION, TvContract.PreviewPrograms.COLUMN_POSTER_ART_URI,
            TvContract.PreviewPrograms.COLUMN_THUMBNAIL_URI, TvContract.PreviewPrograms.COLUMN_INTENT_URI), null, null, null)?.use { c ->
            while (c.moveToNext() && l.size < max) {
                val pacote = c.getString(1) ?: continue
                if (pacote == ctx.packageName) continue
                val titulo = c.getString(3)?.trim().orEmpty()
                if (titulo.isEmpty()) continue
                l += Card(c.getLong(0), pacote, canais[c.getLong(2)].orEmpty(), titulo,
                    (c.getString(4) ?: c.getString(5))?.trim()?.lineSequence()?.firstOrNull().orEmpty(),
                    c.getString(6)?.takeIf { it.isNotBlank() } ?: c.getString(7)?.takeIf { it.isNotBlank() }, c.getString(8))
            }
        }
        l
    }.getOrDefault(emptyList())

    /**
     * Até [max] cartões, um de cada app por vez (sem isso a coluna seria só do app com mais cartões). Puro
     * (AppChannelsTest); a ordem dentro de cada app é a do provedor (o app põe o mais importante primeiro).
     */
    fun intercalar(cards: List<Card>, max: Int): List<Card> {
        val porApp = LinkedHashMap<String, ArrayDeque<Card>>()
        for (c in cards) porApp.getOrPut(c.pacote) { ArrayDeque() }.addLast(c)
        val r = ArrayList<Card>()
        while (r.size < max && porApp.values.any { it.isNotEmpty() })
            for (fila in porApp.values) { if (r.size >= max) break; fila.removeFirstOrNull()?.let { r += it } }
        return r
    }

    /** Os cartões de um app, com o nome da 1ª fileira dele (para o título da vitrine). Puro. */
    fun doApp(cards: List<Card>, pacote: String): List<Card> = cards.filter { it.pacote == pacote }

    /** Abre o cartão como o app pediu; sem intent (ou intent inválido), abre o app. */
    fun abrir(ctx: Context, card: Card): Boolean = runCatching {
        val doApp = ctx.packageManager.getLeanbackLaunchIntentForPackage(card.pacote) ?: ctx.packageManager.getLaunchIntentForPackage(card.pacote)
        val i = card.intent?.let { runCatching { Intent.parseUri(it, Intent.URI_INTENT_SCHEME) }.getOrNull() }
            ?.let { preso(it, card.pacote) } ?: doApp ?: return@runCatching false
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(i); true
    }.getOrDefault(false)

    /**
     * O intent que outro app gravou no cartão, preso ao pacote dele (caça 02/12/2026). Qualquer app publica cartões, e
     * quem abre é a tela inicial, com o nosso uid: um `intent:` apontando para uma tela NOSSA não exportada (consentimento
     * do Cuidar de longe, lembrete falso, player com outro endereço) abria do mesmo jeito. Um seletor (`SEL;`) sem pacote
     * derrubava a HOME no OK (setPackage com seletor lança). Agora: sem seletor, sem clipData e sem dar acesso a URI; um
     * componente de outro pacote = o intent não vale (abre o app). Devolve null quando não serve.
     */
    fun preso(i: Intent, pacote: String): Intent? {
        i.selector = null
        i.clipData = null
        i.flags = i.flags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
            Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION).inv()
        val comp = i.component
        if (comp != null && comp.packageName != pacote) return null
        if (i.`package` != null && i.`package` != pacote) return null
        if (comp == null) i.`package` = pacote
        return i
    }

    // ------------------------------------------------------------------ capas

    // Capas já baixadas, reduzidas, na memória única de imagens (ImageCache, refatoração G 02/12/2026; antes um cache
    // próprio de 4 MB). A referência fraca do #1041 (capa que saiu do teto mas ainda está num cartão na tela volta sem
    // decodificar de novo) agora é do ImageCache e vale para todas as imagens.
    // Quem espera cada capa em curso. Só um pedido por endereço vai à rede, mas TODOS os que pediram são avisados: a
    // cruz redesenhada (ou a vitrine reaberta) com a busca no meio cria outro desenho da mesma capa, e ele ficava com o
    // ícone do app até a próxima troca, porque só o primeiro (já fora da tela) recebia a imagem (24/12/2026).
    private val esperando = HashMap<String, MutableList<(Bitmap) -> Unit>>()
    private fun chave(uri: String) = "channel|$uri"

    fun capaPronta(uri: String): Bitmap? = ImageCache.get(chave(uri))

    /** Busca a capa fora da tela (content://, android.resource:// ou https) e avisa em [pronta] (na thread de fundo). */
    fun pedirCapa(ctx: Context, uri: String, larguraPx: Int, pronta: (Bitmap) -> Unit) {
        capaPronta(uri)?.let { pronta(it); return }
        synchronized(esperando) {
            esperando[uri]?.let { it += pronta; return }
            esperando[uri] = arrayListOf(pronta)
        }
        val app = ctx.applicationContext
        Fundo.rodar("capa-canal") {
            var bmp: Bitmap? = null
            try {
                bmp = baixarCapa(app, uri, larguraPx)?.also { ImageCache.put(chave(uri), it) }
            } catch (e: Exception) {
                android.util.Log.w("TvLauncher.Canais", "capa não veio: ${e.javaClass.simpleName}")
            } finally {
                // Sai da lista e avisa: quem pedir daqui em diante acha a capa na memória ou começa outra busca.
                val quem = synchronized(esperando) { esperando.remove(uri) }.orEmpty()
                bmp?.let { b -> quem.forEach { it(b) } }
            }
        }
    }

    private fun baixarCapa(app: Context, uri: String, larguraPx: Int): Bitmap? {
        val b = if (uri.startsWith("http")) {
            if (!uri.startsWith("https://")) return null   // nada de http aberto
            ImageCache.download(Http.Request(uri, connectMs = 6000, readMs = 8000), 3_000_000)
        } else app.contentResolver.openInputStream(android.net.Uri.parse(uri))?.use { Http.readLimited(it, 3_000_000, false) }
        // Largura em potência de 2 e depois exatamente [larguraPx] (exactTarget): a capa fica do tamanho do cartão.
        // Capa JPEG em RGB_565 (04/12/2026): metade da memória; na Sala eram 10 capas de 480x360, 5,8 MB em ARGB.
        return Images.decodeSized("home/AppChannels", b ?: return null, SampleSize.Mode.WIDTH_HALF, larguraPx, exactTarget = true, jpeg565 = true) { w, _ -> w > 0 }
    }
}

/**
 * Capa de um cartão, cortada ao centro (16:9 dentro de qualquer quadro) com os cantos do Estilo. Enquanto a capa não
 * chega, desenha [reserva] (o ícone do app). Sem tamanho próprio: ocupa o quadro que a view der.
 */
class PosterDrawable(ctx: Context, private val uri: String?, private val reserva: Drawable?) : Drawable() {
    private var bmp: Bitmap? = uri?.let { AppChannels.capaPronta(it) }
    private val pinta = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val origem = Rect()
    private val destino = RectF()
    private val molde = Path()
    private val raio = Estilo.RAIO_PEQUENO * ctx.resources.displayMetrics.density

    private val app = ctx.applicationContext

    init { pedirSeFalta() }

    /** A capa ainda não veio (sem internet, por exemplo): pede de novo. Quem guarda o desenho chama a cada atualização. */
    fun pedirSeFalta() {
        if (bmp != null || uri == null) return
        val ui = android.os.Handler(android.os.Looper.getMainLooper())
        AppChannels.pedirCapa(app, uri, (240 * app.resources.displayMetrics.density).toInt()) { b -> ui.post { bmp = b; invalidateSelf() } }
    }

    override fun draw(c: Canvas) {
        val b = bounds
        val img = bmp
        if (img == null) { reserva?.let { it.bounds = b; it.draw(c) }; return }
        // Corte central: a parte da imagem com a proporção do quadro.
        val k = maxOf(b.width().toFloat() / img.width, b.height().toFloat() / img.height)
        val w = (b.width() / k).toInt(); val h = (b.height() / k).toInt()
        origem.set((img.width - w) / 2, (img.height - h) / 2, (img.width + w) / 2, (img.height + h) / 2)
        destino.set(b)
        molde.reset(); molde.addRoundRect(destino, raio, raio, Path.Direction.CW)
        c.save(); c.clipPath(molde); c.drawBitmap(img, origem, destino, pinta); c.restore()
    }

    override fun setAlpha(alpha: Int) { pinta.alpha = alpha; reserva?.alpha = alpha }
    override fun setColorFilter(cf: ColorFilter?) { pinta.colorFilter = cf }
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
