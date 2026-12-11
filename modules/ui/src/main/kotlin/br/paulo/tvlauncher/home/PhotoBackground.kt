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
import android.view.View
import br.paulo.tvlauncher.DesignTokens
import br.paulo.tvlauncher.image.Images
import br.paulo.tvlauncher.observer.AfterFirstFrame
import br.paulo.tvlauncher.observer.ColdOpenDefer
import br.paulo.tvlauncher.settings.Extras

// Saiu de StripBackground.kt na fase 5 da refatoração G (09/12/2026), sem mudar comportamento.
/** A foto de fundo da barra única, com véus de leitura. Lê o arquivo fora da tela ([emSegundoPlano]). */
class PhotoBackground(ctx: Context, private var escolha: StripBackground.Choice,
                      private val emSegundoPlano: (() -> Unit) -> Unit) : View(ctx), FundoVivo {
    /**
     * A foto lida, só até virar a [pronta] (04/12/2026): depois ela é largada. Na Sala a foto (1599x899 em RGB_565, 2,9 MB)
     * ficava viva ao lado da imagem pronta (5,8 MB) sem ser desenhada (EXTRAS leveza: home/StripBackground 8,9 MB).
     */
    private var foto: Bitmap? = null
    /** A foto mostrada: a própria [escolha], ou, com "Com o tempo", a da cena atual (Vale, Serra ou Noite). */
    private var mostrada: StripBackground.Choice? = StripBackground.fotoAgora(ctx, escolha)
    /** A foto mostrada agora (teste de telas). */
    val fotoMostrada: StripBackground.Choice? get() = mostrada
    /**
     * A imagem pronta de antes, que some aos poucos quando a nova chega (troca com esmaecer, bloco 5). É a pronta, com os
     * véus: misturar as duas prontas dá o mesmo que pôr os véus sobre a mistura das fotos (o véu é igual nas duas).
     */
    private var anterior: Bitmap? = null
    private var mistura = 1f

    /** Larga a foto e a anterior (a view já saiu da tela): 8 MB que o descanso não precisa segurar atrás da mídia. */
    override fun soltar() { foto = null; anterior = null; pronta = null; mistura = 1f }
    private val pinta = Paint(Paint.FILTER_BITMAP_FLAG)
    private val pintaNova = Paint(Paint.FILTER_BITMAP_FLAG)
    private val veu = Paint()
    private val origem = Rect()
    private val destino = RectF()

    init { carregar() }

    private fun carregar() {
        val pedida = mostrada
        val asset = pedida?.asset ?: return
        emSegundoPlano {
            val b = runCatching { context.assets.open(asset).use { Images.decodeStream("home/PhotoBackground", it, null, BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.RGB_565
                inSampleSize = HomeDrawDebug.divisorDoFundo()   // A/B fundo_metade/fundo_quarto; 1 = foto inteira
            }) } }.getOrNull()
            post {
                // Duas leituras podem correr juntas (no descanso o fundo usa várias linhas): uma foto que já não é a
                // pedida chega e é descartada, senão a de antes podia ficar na tela com [mostrada] dizendo outra.
                if (pedida != mostrada) return@post
                recarregando = false
                if (b == null) { foto = null; pronta = null; anterior = null; mistura = 1f; invalidate(); return@post }
                // a primeira entra direto; as outras esmaecem por cima da de antes (600 ms)
                val antes = pronta
                if (antes == null) { foto = b; invalidate(); return@post }
                anterior = antes; pronta = null; foto = b; mistura = 0f
                android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = TROCA_MS
                    addUpdateListener { mistura = it.animatedValue as Float; invalidate() }
                    addListener(object : android.animation.AnimatorListenerAdapter() {
                        override fun onAnimationEnd(a: android.animation.Animator) { anterior = null; mistura = 1f; invalidate() }
                    })
                }.start()
            }
        }
    }

    /**
     * "Com o tempo" (plano "Clima", PR 4): a HOME chama a cada minuto e a cada clima novo, o descanso também; a cena sai
     * do clima salvo ([StripBackground.savedInput]), não do código de [e] (revisão do #827: entrada única).
     * A foto só troca quando a cena muda e já ficou [br.paulo.tvlauncher.weather.WeatherScene.SEGURA_MS] na tela
     * (sem dado: fica a última); a troca reusa o esmaecer de [TROCA_MS]. As outras escolhas não dependem do tempo.
     */
    override fun atualizar(e: EstadoCeu) {
        if (escolha != StripBackground.Choice.WEATHER) return
        val f = StripBackground.observe(context, e)   // a cena da TV, do clima salvo (a mesma do vidro e do painel)
        if (f == mostrada) return
        mostrada = f
        carregar()
    }

    override fun proximo(): Boolean {
        if (escolha == StripBackground.Choice.WEATHER) return false   // a foto segue o tempo: "Novo fundo agora" não troca
        escolha = StripBackground.nextPhoto(escolha)
        mostrada = escolha
        Extras.definirNumero(context, StripBackground.KEY, escolha.ordinal)
        carregar()
        return true
    }

    /** centerCrop da foto [img] na tela inteira. */
    private fun recortar(c: Canvas, img: Bitmap, w: Float, h: Float, p: Paint) {
        val escala = maxOf(w / img.width, h / img.height)
        val vw = (w / escala).toInt(); val vh = (h / escala).toInt()
        val x0 = (img.width - vw) / 2; val y0 = (img.height - vh) / 2
        origem.set(x0, y0, x0 + vw, y0 + vh); destino.set(0f, 0f, w, h)
        c.drawBitmap(img, origem, destino, p)
    }

    private companion object { const val TROCA_MS = 600L; const val MAX_REFEITAS = 4 }

    private fun noite(alfa: Int) = (alfa shl 24) or (DesignTokens.NIGHT and 0xFFFFFF)

    /**
     * Imagem pronta (30/11/2026, otimização geral): a HOME parada pintava foto + 2 véus de tela cheia a cada quadro
     * (~10-14 ms de placa de vídeo na Sala, mediana 19-23 ms por quadro andando na barra). Agora foto e véus são pintados
     * UMA vez numa imagem do tamanho do recorte da foto (1600x900 na TV) e cada quadro só desenha essa imagem esticada,
     * como já se fazia com a foto. A troca com esmaecer desenha direto.
     * Mesmo jeito do GlassDrawable (#737).
     */
    private var pronta: Bitmap? = null
    /** Tamanho da view quando a [pronta] foi feita: outra proporção pede a foto de novo ([recarregar]). */
    private var prontaW = 0
    private var prontaH = 0
    private var refeitas = 0
    private var recarregando = false
    private val destinoPronta = RectF()

    /**
     * Abertura a frio, parte `fundo` (11/12/2026). Porquê: a amostragem da Sala pôs a [fazerPronta] (pintar foto + véus
     * numa imagem, na CPU, ~30-50 ms) dentro do 1º quadro da HOME. Para quê: o 1º quadro sair antes. Como: até o 1º
     * quadro a foto é desenhada direto ([desenharDireto], mesmo resultado, PhotoBackgroundBakedTest); a pronta é feita no
     * quadro seguinte ([AfterFirstFrame], teto 3 s). Depois do 1º quadro (foto trocada, HOME recriada) nada muda.
     * Desliga com `EXTRAS --es o abertura_ab --es desligar fundo` ([ColdOpenDefer]).
     */
    private var prontaLiberada = false
    private var prontaPedida = false

    /** true = ainda não é hora de fazer a pronta (desenhar direto neste quadro). */
    private fun esperarPronta(): Boolean {
        if (prontaLiberada) return false
        if (!ColdOpenDefer.ligada("fundo") || android.os.Build.FINGERPRINT == "robolectric") { prontaLiberada = true; return false }
        if (!prontaPedida) {
            prontaPedida = true
            // Depois do 1º quadro o run roda na hora (aqui dentro): aí a pronta sai neste mesmo onDraw.
            AfterFirstFrame.run(3_000L) { prontaLiberada = true; invalidate() }
        }
        return !prontaLiberada
    }

    override fun onDraw(c: Canvas) {
        foto?.let { img ->
            if (esperarPronta()) { desenharDireto(c); return }
            fazerPronta(img)?.let { pronta = it; foto = null; levarParaPlaca(it) }
        }
        val b = pronta
        if (b == null) { desenharDireto(c); return }
        if (outraProporcao()) recarregar()
        destinoPronta.set(0f, 0f, width.toFloat(), height.toFloat())
        val antes = anterior
        if (antes != null) {
            c.drawBitmap(antes, null, destinoPronta, pinta)
            pintaNova.alpha = (mistura * 255).toInt()
            c.drawBitmap(b, null, destinoPronta, pintaNova)
        } else c.drawBitmap(b, null, destinoPronta, pinta)
    }

    /**
     * A pronta só na placa de vídeo (04/12/2026, memória da HOME). Desenhada, ela existe duas vezes: os pixels na memória
     * do app (5,8 MB na Sala, EXTRAS leveza) e a textura que a RenderThread sobe para desenhar. Uma cópia HARDWARE vive só
     * na placa; trocada, a de software é largada e o coletor devolve os 5,8 MB. Mesma imagem, mesma cara.
     * Fora da thread da tela (a cópia sobe a imagem para a placa). Só com aceleração: uma imagem HARDWARE não desenha num
     * Canvas de software (o teste de telas, Robolectric, desenha assim e fica com a de software).
     */
    private fun levarParaPlaca(b: Bitmap) {
        if (!isHardwareAccelerated || "fundo_gpu" in HomeDrawDebug.desligadas) return
        emSegundoPlano {
            val gpu = runCatching { Images.copy("home/PhotoBackground", b, Bitmap.Config.HARDWARE, false) }.getOrNull() ?: return@emSegundoPlano
            // Outra pronta no meio (foto nova, outro tamanho): esta cópia já não serve e fica para o coletor.
            post { if (pronta === b) { pronta = gpu; invalidate() } }
        }
    }

    /** A view mudou de proporção depois da pronta (mais de 1%): esticar entortaria a foto. */
    private fun outraProporcao(): Boolean {
        if (width <= 0 || height <= 0 || prontaW <= 0 || prontaH <= 0) return false
        return kotlin.math.abs(width.toFloat() / height - prontaW.toFloat() / prontaH) > 0.01f * prontaW / prontaH
    }

    /** Lê a foto de novo para refazer a pronta no tamanho novo (no máximo [MAX_REFEITAS] vezes; depois fica esticada). */
    private fun recarregar() {
        if (recarregando || refeitas >= MAX_REFEITAS) return
        refeitas++; recarregando = true
        carregar()
    }

    /** A imagem pronta da foto [img] no tamanho atual; null = desenhar direto (sem tamanho ou sem memória). */
    private fun fazerPronta(img: Bitmap): Bitmap? {
        if (width <= 0 || height <= 0) return null
        val escala = maxOf(width.toFloat() / img.width, height.toFloat() / img.height)
        val pw = (width / escala).toInt().coerceIn(1, img.width); val ph = (height / escala).toInt().coerceIn(1, img.height)
        val b = runCatching { Images.create("home/PhotoBackground", pw, ph, Bitmap.Config.ARGB_8888) }.getOrNull() ?: return null
        val cc = Canvas(b)
        cc.scale(pw / width.toFloat(), ph / height.toFloat())
        desenharFoto(cc, img)
        // O desenho começa com a cor da noite cheia, então a imagem é opaca; marcada assim, a placa de vídeo copia a tela
        // cheia sem misturar com o que está atrás (04/12/2026, mesma cara: PhotoBackgroundBakedTest.fundoOpacoMesmaCara).
        b.setHasAlpha(false)
        prontaW = width; prontaH = height
        return b
    }

    /**
     * O desenho de sempre (foto e véus de leitura), direto no [c]: só quando a pronta não deu para fazer, e no teste que
     * compara os dois. A troca com esmaecer fica para a pronta (aqui a foto nova entra de uma vez).
     */
    fun desenharDireto(c: Canvas) {
        val img = foto
        if (img == null) { c.drawColor(DesignTokens.NIGHT); return }
        desenharFoto(c, img)
    }

    /** Foto [img] recortada na tela inteira e os véus de cima e de baixo, sobre o Noite. A imagem pronta é feita com ele. */
    private fun desenharFoto(c: Canvas, img: Bitmap) {
        val w = width.toFloat(); val h = height.toFloat()
        c.drawColor(DesignTokens.NIGHT)
        recortar(c, img, w, h, pinta)
        // Véu de cima (atrás da Ilha) e de baixo (atrás da linha do mundo, que começa a 76% da altura, e dos cards).
        veu.shader = LinearGradient(0f, 0f, 0f, h * 0.28f, noite(0x8C), noite(0), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h * 0.28f, veu)
        veu.shader = LinearGradient(0f, h * 0.45f, 0f, h * 0.8f, noite(0), noite(0xD9), Shader.TileMode.CLAMP)
        c.drawRect(0f, h * 0.45f, w, h, veu)
        veu.shader = null
    }
}
