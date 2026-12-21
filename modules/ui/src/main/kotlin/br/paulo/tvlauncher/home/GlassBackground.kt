package br.paulo.tvlauncher.home

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.os.Trace
import br.paulo.tvlauncher.DesignTokens
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.image.Images
import br.paulo.tvlauncher.observer.ColdOpenDefer

// O vidro das outras telas (a foto da barra borrada) e o seu Drawable.
// Saiu de StripBackground.kt na fase 5 da refatoração G (09/12/2026), sem mudar comportamento.

/**
 * O fundo das outras telas quando a HOME é a barra única: a MESMA foto da barra, borrada e escurecida (coerência das
 * telas, proposta A "Vidro da paisagem", 24/11/2026).
 * Porquê: saindo da barra para Configurações, Rádio ou Despertador, o fundo virava grafite liso e parecia outro app.
 * Para quê: a pessoa sente que continua no mesmo lugar; o borrão e o véu deixam o texto tão legível quanto no grafite.
 * Como: lê a foto em 1/8 do tamanho (200 x 112), borra com 3 passadas de caixa (fica perto de um desfoque gaussiano) e
 * guarda numa cache por foto; cada tela só desenha o bitmap esticado com filtro e o véu Noite por cima.
 */
object GlassBackground {
    /** Véu Noite por cima da foto borrada: 70% segura o contraste do texto creme (medido nas telas). */
    const val VEU = 0xB3
    private const val REDUCAO = 8
    private const val RAIO = 3
    private const val PASSADAS = 3
    private val cache = HashMap<StripBackground.Choice, Bitmap>()
    private val nitidas = HashMap<StripBackground.Choice, Bitmap>()

    /** Onde a gaveta começa, em fração da altura da tela: a foto fica livre acima disso (Paulo escolheu, 24/11/2026). */
    const val GAVETA_TOPO = 0.36f

    /**
     * O fundo da Gaveta (proposta B): a foto NÍTIDA (metade do tamanho, 800 x 450, em RGB 565: ~700 KB) com o véu de cima
     * (atrás da pílula) e o véu Noite que vira painel a partir de [GAVETA_TOPO]. Null quando não há foto.
     */
    fun drawer(ctx: Context): android.graphics.drawable.Drawable? = nitida(ctx)?.let { GlassDrawable(it, gaveta = true) }

    /**
     * O fundo do jeito Barra (proposta C) nas telas de entrada: a mesma foto nítida da Gaveta, livre na metade de cima e
     * escurecendo para o Noite embaixo, atrás da fileira de cards (como a HOME). Null quando não há foto.
     */
    fun strip(ctx: Context): android.graphics.drawable.Drawable? = nitida(ctx)?.let { GlassDrawable(it, barra = true) }

    /**
     * O fundo de toda tela desde 26/11/2026 (Paulo aprovou a prévia "Arte com véu"): a foto nítida inteira sob um véu
     * Noite em degradê, mais leve no alto e firme embaixo, o mesmo das Fileiras. Null quando não há foto.
     */
    fun veiled(ctx: Context): android.graphics.drawable.Drawable? = nitida(ctx)?.let { GlassDrawable(it, tudo = true) }

    /** A foto da barra em metade do tamanho (800 x 450, RGB 565: ~700 KB), guardada só a da escolha atual. */
    private fun nitida(ctx: Context): Bitmap? {
        val escolha = StripBackground.fotoAgora(ctx) ?: return null   // "Com o tempo": a foto da cena, como na barra
        val asset = escolha.asset ?: return null
        return synchronized(nitidas) {
            nitidas[escolha] ?: runCatching {
                ctx.assets.open(asset).use {
                    Images.decodeStream("home/GlassBackground", it, null, BitmapFactory.Options().apply { inSampleSize = 2; inPreferredConfig = Bitmap.Config.RGB_565 })
                }
            }.getOrNull()?.also { nitidas.clear(); nitidas[escolha] = it }
        }
    }

    /** O fundo de vidro, ou null quando a HOME não é a barra ou o fundo da barra não é foto (aí fica o grafite). */
    fun of(ctx: Context): android.graphics.drawable.Drawable? {
        val escolha = StripBackground.fotoAgora(ctx) ?: return null
        val asset = escolha.asset ?: return null
        val bmp = synchronized(cache) {
            cache[escolha] ?: runCatching {
                ctx.assets.open(asset).use {
                    Images.decodeStream("home/GlassBackground", it, null, BitmapFactory.Options().apply { inSampleSize = REDUCAO })
                }
            }.getOrNull()?.let { borrar(it) }?.also { cache[escolha] = it }
        } ?: return null
        return GlassDrawable(bmp)
    }

    /**
     * Deixa pronta, no fundo, a foto que a próxima tela vai pedir (caça 03/12/2026). Sem isto a primeira tela do processo,
     * a primeira depois de um aperto de memória ([soltar]) ou de uma troca de cena do "Com o tempo" lia o JPEG do asset
     * (e borrava, no Vidro) no onCreate, na thread da tela. Chamado a cada tela nossa que começa (LauncherApp): com a foto
     * já guardada custa só a escolha e a busca no mapa.
     */
    fun aquecer(ctx: Context) {
        val app = ctx.applicationContext
        br.paulo.tvlauncher.Fundo.rodar("fundo-aquecer") {
            nitida(app)
            if (ScreenStyle.of(app) == ScreenStyle.GLASS) of(app)
        }
    }

    /**
     * Memória apertada (LauncherApp.onTrimMemory, refatoração G etapa 5, 02/12/2026): esquece as fotos guardadas. Só solta
     * a referência, NUNCA recycle(): o [GlassDrawable] de uma tela aberta segura o bitmap dele e continua desenhando; a
     * próxima tela lê do asset de novo ([of]/[nitida] refazem quando falta).
     */
    fun soltar() {
        synchronized(cache) { cache.clear() }
        synchronized(nitidas) { nitidas.clear() }
    }

    /** Desfoque de caixa separável, [PASSADAS] vezes, num bitmap pequeno. Devolve um bitmap novo (o original é solto). */
    private fun borrar(b: Bitmap): Bitmap {
        val w = b.width; val h = b.height
        val px = IntArray(w * h); b.getPixels(px, 0, w, 0, 0, w, h)
        repeat(PASSADAS) { caixa(px, w, h, RAIO) }
        return Images.create("home/GlassBackground", px, w, h, Bitmap.Config.ARGB_8888).also { if (it !== b) b.recycle() }
    }

    /** Uma passada de caixa (horizontal e depois vertical) com borda presa. Puro sobre o vetor: testável. */
    fun caixa(px: IntArray, w: Int, h: Int, r: Int) {
        val tmp = IntArray(px.size)
        fun passo(origem: IntArray, destino: IntArray, n: Int, linhas: Int, idx: (Int, Int) -> Int) {
            for (l in 0 until linhas) for (i in 0 until n) {
                var a = 0; var rr = 0; var g = 0; var bb = 0
                for (k in -r..r) {
                    val c = origem[idx(l, (i + k).coerceIn(0, n - 1))]
                    a += c ushr 24; rr += c shr 16 and 0xFF; g += c shr 8 and 0xFF; bb += c and 0xFF
                }
                val q = 2 * r + 1
                destino[idx(l, i)] = (a / q shl 24) or (rr / q shl 16) or (g / q shl 8) or (bb / q)
            }
        }
        passo(px, tmp, w, h) { l, i -> l * w + i }
        passo(tmp, px, h, w) { l, i -> i * w + l }
    }
}

/** Desenha a foto borrada em "centerCrop" com filtro e o véu Noite por cima. Opaco. */
class GlassDrawable(private val foto: Bitmap, private val gaveta: Boolean = false, val barra: Boolean = false,
                    private val tudo: Boolean = false) : android.graphics.drawable.Drawable() {
    /** As tintas de um desenho. Cada thread com as suas: a imagem pronta é feita fora da tela enquanto a tela desenha. */
    private class Tintas {
        val pinta = Paint(Paint.FILTER_BITMAP_FLAG)
        val veu = Paint().apply { color = (GlassBackground.VEU shl 24) or (DesignTokens.NIGHT and 0xFFFFFF) }
        val degrade = Paint()
        val destino = RectF()
    }
    private val tintas = Tintas()
    private val origem = Rect()

    /**
     * Imagem pronta (30/11/2026, #714): foto + véus pintados UMA vez, no tamanho do recorte da foto (~800 x 450, ~1,4 MB),
     * e cada quadro desenha só ela. Antes eram 3-4 camadas de tela cheia por quadro, e o Chromecast não dá conta: na
     * Sala a Rádio ia a 61 ms por quadro; sem o fundo e o véu da coluna, 11 ms. A foto sai igual (o recorte é copiado
     * 1:1 e ampliado como antes); só os degradês são feitos na resolução da foto (SinglePassBackgroundTest mede).
     */
    private var pronta: Bitmap? = null
    private val pintaPronta = Paint(Paint.FILTER_BITMAP_FLAG)
    /** Trocas de tamanho da imagem pronta; um tamanho que muda o tempo todo (animação) volta a pintar direto. */
    private var refeitas = 0

    /** Tudo o que a imagem pronta precisa saber, copiado: quem a faz pode estar em outra thread. */
    private data class Pedido(val area: Rect, val origem: Rect, val pw: Int, val ph: Int, val sobre: ((Canvas, Float, Float) -> Unit)?)
    /**
     * A imagem pronta que está sendo feita agora, fora da thread da tela (21/12/2026). Porquê: no trace da Sala, fazer a
     * imagem segurava a thread da tela 75-105 ms dentro do 1º quadro de Rádio e de Podcasts. Para quê: a tela aparecer
     * antes. Como: até ela ficar pronta o fundo é pintado direto na placa de vídeo (mesmo desenho, [pintar]), como a foto
     * da HOME (PhotoBackground, #2071). Num Canvas de software (teste de telas) continua feita na hora.
     * Desliga com `EXTRAS --es o abertura_ab --es desligar vidro` ([ColdOpenDefer]).
     */
    private var emPreparo: Pedido? = null

    /**
     * O que vai por cima, dentro da imagem pronta, nas coordenadas da tela (0..w, 0..h). A CruzOuvir põe aqui o véu da
     * coluna enquanto não há arte do que toca entre o fundo e ele: uma camada de tela cheia a menos por quadro.
     */
    var sobre: ((Canvas, Float, Float) -> Unit)? = null
        set(v) { if (field !== v) { field = v; pronta = null; emPreparo = null; invalidateSelf() } }

    override fun draw(c: Canvas) {
        val w = bounds.width(); val h = bounds.height()
        if (w <= 0 || h <= 0) return
        recortar(w.toFloat(), h.toFloat())
        // No tamanho do recorte, a foto nítida (800 x 450) é copiada 1:1 e ampliada como antes. A foto do Vidro (borrada,
        // 1/8) é pequena demais para os degradês: aí a imagem pronta fica com metade da tela.
        val cheia = origem.width() >= w / 4
        val pw = if (cheia) origem.width() else (w + 1) / 2; val ph = if (cheia) origem.height() else (h + 1) / 2
        var b = pronta
        if (b == null || b.width != pw || b.height != ph || b.isRecycled) {
            if (pw <= 0 || ph <= 0) { direto(c); return }
            val pedido = Pedido(Rect(bounds), Rect(origem), pw, ph, sobre)
            if (emPreparo == pedido) { direto(c); return }
            if (b != null && (b.width != pw || b.height != ph)) refeitas++
            if (refeitas > MAX_REFEITAS) { direto(c); return }
            if (c.isHardwareAccelerated && ColdOpenDefer.ligada("vidro")) { prepararNoFundo(pedido); direto(c); return }
            b = fazerPronta(pedido)
            pronta = b
        }
        c.drawBitmap(b, null, bounds, pintaPronta)
    }

    /** Faz a imagem do [pedido] fora da thread da tela e a entrega nela; se o pedido mudou no meio, a imagem é largada. */
    private fun prepararNoFundo(pedido: Pedido) {
        emPreparo = pedido
        Fundo.rodar("fundo-vidro") {
            val b = fazerPronta(pedido)
            Handler(Looper.getMainLooper()).post {
                if (emPreparo === pedido) { emPreparo = null; pronta = b; invalidateSelf() }
            }
        }
    }

    /** A imagem pronta do [p]: só usa o que está no pedido e tintas próprias (roda em qualquer thread). */
    private fun fazerPronta(p: Pedido): Bitmap {
        Trace.beginSection("GlassDrawable.pronta")
        try {
            val b = Images.create("home/GlassBackground", p.pw, p.ph, Bitmap.Config.ARGB_8888)
            val c = Canvas(b)
            c.scale(p.pw / p.area.width().toFloat(), p.ph / p.area.height().toFloat())
            c.translate(-p.area.left.toFloat(), -p.area.top.toFloat())
            pintar(c, p.area, p.origem, Tintas())
            sobreDireto(c, p.area, p.sobre)
            return b
        } finally { Trace.endSection() }
    }

    /** O fundo e o que vai por cima dele, pintados direto em [c], sem a imagem pronta. */
    private fun direto(c: Canvas) { pintar(c, bounds, origem, tintas); sobreDireto(c, bounds, sobre) }

    private fun sobreDireto(c: Canvas, area: Rect, f: ((Canvas, Float, Float) -> Unit)?) {
        if (f == null) return
        c.save(); c.translate(area.left.toFloat(), area.top.toFloat()); f(c, area.width().toFloat(), area.height().toFloat()); c.restore()
    }

    /** O pedaço da foto que cobre a tela ("centerCrop"). */
    private fun recortar(w: Float, h: Float) {
        val escala = maxOf(w / foto.width, h / foto.height)
        val vw = (w / escala).toInt().coerceAtMost(foto.width); val vh = (h / escala).toInt().coerceAtMost(foto.height)
        val x0 = (foto.width - vw) / 2; val y0 = (foto.height - vh) / 2
        origem.set(x0, y0, x0 + vw, y0 + vh)
    }

    /** O desenho de antes (foto recortada + véu do modo), em [c] nas coordenadas de [area]. */
    private fun pintar(c: Canvas, area: Rect, origem: Rect, t: Tintas) {
        val h = area.height().toFloat()
        t.destino.set(area)
        // O Noite por baixo só aparece se a foto tiver transparência: a foto cobre a tela toda (recorte que preenche).
        // Era uma camada de tela cheia a mais em todo quadro (30/11/2026, Rádio/Jogos a ~30 quadros/s na Sala;
        // SinglePassBackgroundTest confere que o pixel não muda).
        if (foto.hasAlpha()) c.drawColor(DesignTokens.NIGHT)
        c.drawBitmap(foto, origem, t.destino, t.pinta)
        if (barra) { barra(c, area, t.degrade); return }
        if (tudo) { veuInteiro(c, area, t.degrade); return }
        if (!gaveta) { c.drawRect(t.destino, t.veu); return }
        // Gaveta: véu de cima atrás da pílula (como na barra) e o painel Noite que sobe um pouco antes do conteúdo.
        val y = area.top.toFloat()
        val topo = y + h * GlassBackground.GAVETA_TOPO
        val degrade = t.degrade
        val noite = DesignTokens.NIGHT and 0xFFFFFF
        degrade.shader = LinearGradient(0f, y, 0f, y + h * 0.22f, (0x8C shl 24) or noite, noite, Shader.TileMode.CLAMP)
        c.drawRect(area.left.toFloat(), y, area.right.toFloat(), y + h * 0.22f, degrade)
        degrade.shader = LinearGradient(0f, topo - h * 0.16f, 0f, topo + h * 0.04f, noite, (0xF2 shl 24) or noite, Shader.TileMode.CLAMP)
        c.drawRect(area.left.toFloat(), topo - h * 0.16f, area.right.toFloat(), area.bottom.toFloat(), degrade)
        degrade.shader = null
    }

    /** Barra: véu de cima atrás do título e da pílula; embaixo a foto escurece até o Noite atrás dos cards. */
    private fun barra(c: Canvas, area: Rect, degrade: Paint) {
        val h = area.height().toFloat()
        val t = area.top.toFloat(); val l = area.left.toFloat(); val r = area.right.toFloat()
        val noite = DesignTokens.NIGHT and 0xFFFFFF
        degrade.shader = LinearGradient(0f, t, 0f, t + h * 0.26f, (0x99 shl 24) or noite, noite, Shader.TileMode.CLAMP)
        c.drawRect(l, t, r, t + h * 0.26f, degrade)
        degrade.shader = LinearGradient(0f, t + h * BARRA_DEGRADE, 0f, t + h * BARRA_ESCURO, noite, (0xE6 shl 24) or noite, Shader.TileMode.CLAMP)
        c.drawRect(l, t + h * BARRA_DEGRADE, r, area.bottom.toFloat(), degrade)
        degrade.shader = null
    }
    /**
     * Véu da tela inteira (prévia aprovada 26/11/2026): Noite a 55% no alto, 62% a um terço, 85% a 62% e pleno embaixo.
     * O texto nunca fica sobre a foto crua; a montanha aparece no meio, como nas Fileiras.
     */
    private fun veuInteiro(c: Canvas, area: Rect, degrade: Paint) {
        val h = area.height().toFloat()
        val t = area.top.toFloat()
        val noite = DesignTokens.NIGHT and 0xFFFFFF
        degrade.shader = LinearGradient(0f, t, 0f, t + h,
            intArrayOf((0x8C shl 24) or noite, (0x9E shl 24) or noite, (0xD9 shl 24) or noite, (0xFF shl 24) or noite),
            floatArrayOf(0f, 0.35f, 0.62f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(area.left.toFloat(), t, area.right.toFloat(), area.bottom.toFloat(), degrade)
        degrade.shader = null
    }

    private companion object {
        const val MAX_REFEITAS = 4
        /** Onde a foto começa a escurecer e onde chega ao Noite quase pleno (fração da altura), no jeito Barra. */
        const val BARRA_DEGRADE = 0.38f
        const val BARRA_ESCURO = 0.70f
    }
    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(cf: android.graphics.ColorFilter?) {}
    @Deprecated("Deprecated in Java") override fun getOpacity() = android.graphics.PixelFormat.OPAQUE
}
