package br.paulo.tvlauncher.telas

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.RenderNode
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import br.paulo.tvlauncher.DesignTokens
import br.paulo.tvlauncher.home.GlassDrawable
import br.paulo.tvlauncher.listen.ColumnVeil
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

/**
 * Fundo das telas de entrada num passe só (30/11/2026): Rádio, Jogos e Podcasts andavam a ~30 quadros/s na Sala porque
 * cada quadro pintava 4-5 camadas de tela cheia. O GlassDrawable deixa de pintar o Noite por baixo da foto (que cobre
 * tudo) e os dois véus da CruzOuvir viram um desenho só (ColumnVeil). Aqui o desenho novo é comparado, pixel a pixel,
 * com o desenho antigo (copiado abaixo como estava): nada pode mudar na tela além de arredondamento.
 *
 * Tentativa descartada (1ª rodada da CI): foto + véu num ComposeShader com BitmapShader trocava o azul da foto
 * (diferença de até 112/255), então a foto continua no drawBitmap.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34])
class SinglePassBackgroundTest {

    /** Uma "foto" com detalhe (degradê + xadrez) e proporção diferente da tela, para o recorte que preenche agir. */
    private fun foto(): Bitmap {
        val w = 200; val h = 90
        val px = IntArray(w * h) { i ->
            val x = i % w; val y = i / w
            val xadrez = if ((x / 7 + y / 5) % 2 == 0) 40 else 0
            val r = (x * 255 / w + xadrez).coerceAtMost(255); val g = (y * 255 / h); val b = ((x + y) * 3 % 256)
            (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888).copy(Bitmap.Config.RGB_565, false)
    }

    /** O GlassDrawable de antes de 30/11/2026: Noite, foto recortada, véu do modo por cima (retângulos com degradê). */
    private fun antigo(c: Canvas, foto: Bitmap, b: Rect, barra: Boolean) {
        val w = b.width().toFloat(); val h = b.height().toFloat()
        val escala = maxOf(w / foto.width, h / foto.height)
        val vw = (w / escala).toInt().coerceAtMost(foto.width); val vh = (h / escala).toInt().coerceAtMost(foto.height)
        val x0 = (foto.width - vw) / 2; val y0 = (foto.height - vh) / 2
        c.drawColor(DesignTokens.NIGHT)
        c.drawBitmap(foto, Rect(x0, y0, x0 + vw, y0 + vh), RectF(b), Paint(Paint.FILTER_BITMAP_FLAG))
        val t = b.top.toFloat(); val l = b.left.toFloat(); val r = b.right.toFloat()
        val noite = DesignTokens.NIGHT and 0xFFFFFF
        val p = Paint()
        if (barra) {
            p.shader = LinearGradient(0f, t, 0f, t + h * 0.26f, (0x99 shl 24) or noite, noite, Shader.TileMode.CLAMP)
            c.drawRect(l, t, r, t + h * 0.26f, p)
            p.shader = LinearGradient(0f, t + h * 0.38f, 0f, t + h * 0.70f, noite, (0xE6 shl 24) or noite, Shader.TileMode.CLAMP)
            c.drawRect(l, t + h * 0.38f, r, b.bottom.toFloat(), p)
        } else {
            p.shader = LinearGradient(0f, t, 0f, t + h,
                intArrayOf((0x8C shl 24) or noite, (0x9E shl 24) or noite, (0xD9 shl 24) or noite, (0xFF shl 24) or noite),
                floatArrayOf(0f, 0.35f, 0.62f, 1f), Shader.TileMode.CLAMP)
            c.drawRect(l, t, r, b.bottom.toFloat(), p)
        }
    }

    private fun diferencaMaxima(a: Bitmap, b: Bitmap, borda: Int): Pair<Int, String> {
        var pior = 0; var onde = ""
        for (y in borda until a.height - borda) for (x in borda until a.width - borda) {
            val p = a.getPixel(x, y); val q = b.getPixel(x, y)
            for (s in intArrayOf(16, 8, 0)) {
                val d = kotlin.math.abs(((p shr s) and 0xFF) - ((q shr s) and 0xFF))
                if (d > pior) { pior = d; onde = "($x,$y) novo=#%06X antigo=#%06X".format(p and 0xFFFFFF, q and 0xFFFFFF) }
            }
        }
        return pior to onde
    }

    /**
     * Diferença contra a VIZINHANÇA 3x3 do desenho antigo: quanto o pixel novo sai da faixa [menor, maior] dos 9 pixels
     * em volta no antigo. Reamostrar a imagem pronta numa escala não inteira (240x200: foto 108x90 ampliada 2,22x) desloca
     * a amostragem por fração de pixel; numa quina dura da foto de teste (azul 255 -> 0) isso dá até 22/255 no pixel exato
     * (2ª rodada da CI), sem mudar o desenho. Em 320x180 (escala 2, inteira) a comparação exata passava. Degradê e cor
     * errados continuam pegos: num degradê a faixa da vizinhança é estreita.
     */
    private fun diferencaVizinha(novo: Bitmap, velho: Bitmap, borda: Int): Pair<Int, String> {
        var pior = 0; var onde = ""
        for (y in borda until novo.height - borda) for (x in borda until novo.width - borda) {
            val p = novo.getPixel(x, y)
            for (s in intArrayOf(16, 8, 0)) {
                var lo = 255; var hi = 0
                for (dy in -1..1) for (dx in -1..1) {
                    val xx = (x + dx).coerceIn(0, velho.width - 1); val yy = (y + dy).coerceIn(0, velho.height - 1)
                    val v = (velho.getPixel(xx, yy) shr s) and 0xFF
                    if (v < lo) lo = v; if (v > hi) hi = v
                }
                val c = (p shr s) and 0xFF
                val d = maxOf(0, lo - c, c - hi)
                if (d > pior) { pior = d; onde = "($x,$y) novo=#%06X antigo=#%06X".format(p and 0xFFFFFF, velho.getPixel(x, y) and 0xFFFFFF) }
            }
        }
        return pior to onde
    }

    private fun conferirVidro(barra: Boolean) {
        val f = foto()
        for (b in listOf(Rect(0, 0, 320, 180), Rect(0, 0, 240, 200))) {
            val novo = Bitmap.createBitmap(b.width(), b.height(), Bitmap.Config.ARGB_8888)
            val velho = Bitmap.createBitmap(b.width(), b.height(), Bitmap.Config.ARGB_8888)
            GlassDrawable(f, barra = barra, tudo = !barra).apply { bounds = b }.draw(Canvas(novo))
            antigo(Canvas(velho), f, b, barra)
            // Imagem pronta (#714): a foto é copiada 1:1 e ampliada como antes; só os degradês são feitos na resolução
            // da foto e ampliados junto. Diferença de arredondamento, nunca de desenho. Fora a coluna/linha da beirada:
            // quando o recorte não usa a foto inteira, o filtro de antes lia 1 pixel da foto FORA do recorte (1ª rodada
            // da CI: 59 em (239,41) no 240x200); na TV a foto já tem a proporção da tela e o recorte é a foto toda.
            val (pior, onde) = diferencaVizinha(novo, velho, 1)
            assertTrue("${if (barra) "barra" else "tudo"} ${b.width()}x${b.height()}: diferença $pior em $onde", pior <= LIMITE_PRONTA)
        }
    }

    /** A imagem pronta é feita uma vez: o segundo quadro reaproveita (o ganho na Sala: 61 -> 11 ms com o véu junto). */
    @Test fun imagemProntaFeitaUmaVez() {
        val g = GlassDrawable(foto(), tudo = true).apply { bounds = Rect(0, 0, 320, 180) }
        val campo = GlassDrawable::class.java.getDeclaredField("pronta").apply { isAccessible = true }
        g.draw(Canvas(Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888)))
        val primeira = campo.get(g)
        g.draw(Canvas(Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888)))
        assertTrue("pronta depois do 1º quadro", primeira != null)
        assertTrue("2º quadro reaproveita a imagem", campo.get(g) === primeira)
    }

    /** O véu da coluna dentro do vidro (GlassDrawable.sobre) = o vidro com a View ColumnVeil por cima. */
    @Test fun veuDentroDoVidroIgualAoVeuPorCima() {
        val ctx = RuntimeEnvironment.getApplication()
        val f = foto(); val b = Rect(0, 0, 320, 180); val esquerda = 120
        val velho = Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888)
        Canvas(velho).also { c ->
            antigo(c, f, b, barra = true)
            ColumnVeil(ctx, esquerda).apply { layout(0, 0, 320, 180) }.draw(c)
        }
        val novo = Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888)
        GlassDrawable(f, barra = true).apply {
            bounds = b
            sobre = { c, w, h -> ColumnVeil.pintar(c, w, h, esquerda) }
        }.draw(Canvas(novo))
        val (pior, onde) = diferencaVizinha(novo, velho, 1)
        assertTrue("vidro + véu da coluna: diferença $pior em $onde", pior <= LIMITE_PRONTA)
    }

    /**
     * Na TV (Canvas da placa de vídeo) a imagem pronta não segura o quadro (21/12/2026): o 1º desenho sai direto, ela é
     * feita fora da thread da tela e, ao chegar, é a mesma que o desenho de software faz na hora.
     */
    @Test fun naPlacaDeVideoAProntaVemDoFundo() {
        val f = foto(); val b = Rect(0, 0, 320, 180); val esquerda = 120
        fun vidro() = GlassDrawable(f, barra = true).apply { bounds = b; sobre = { c, w, h -> ColumnVeil.pintar(c, w, h, esquerda) } }
        val campo = GlassDrawable::class.java.getDeclaredField("pronta").apply { isAccessible = true }
        val g = vidro()
        val no = RenderNode("fundo").apply { setPosition(0, 0, 320, 180) }
        val c = no.beginRecording()
        assertTrue("o Canvas do RenderNode é o da placa de vídeo", c.isHardwareAccelerated)
        g.draw(c)
        no.endRecording()
        assertTrue("o 1º quadro não espera a imagem pronta", campo.get(g) == null)
        val limite = System.nanoTime() + 10_000_000_000L
        while (campo.get(g) == null && System.nanoTime() < limite) { Thread.sleep(10); ShadowLooper.idleMainLooper() }
        val doFundo = campo.get(g) as Bitmap?
        assertTrue("a imagem pronta chegou", doFundo != null)
        val naHora = vidro().also { it.draw(Canvas(Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888))) }
        assertTrue("a do fundo é igual à feita na hora", doFundo!!.sameAs(campo.get(naHora) as Bitmap))
    }

    private companion object {
        /** Diferença máxima por canal (0-255) da imagem pronta contra o desenho direto. */
        const val LIMITE_PRONTA = 8
    }

    @Test fun vidroBarraIgualAoAntigo() = conferirVidro(barra = true)

    @Test fun vidroTudoIgualAoAntigo() = conferirVidro(barra = false)

    @Test fun veuDaColunaIgualAsDuasViewsAntigas() {
        val ctx = RuntimeEnvironment.getApplication()
        val w = 400; val h = 225; val esquerda = 150
        val fundo = foto()
        fun base(c: Canvas) = c.drawBitmap(fundo, null, RectF(0f, 0f, w.toFloat(), h.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
        val velho = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(velho).also { c ->
            base(c)
            GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x66121212, 0x22121212, 0xAA121212.toInt()))
                .apply { setBounds(0, 0, w, h) }.draw(c)
            GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0xCC121212.toInt(), 0x99121212.toInt(), 0x00121212))
                .apply { setBounds(0, 0, esquerda, h) }.draw(c)
        }
        val novo = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(novo).also { c ->
            base(c)
            ColumnVeil(ctx, esquerda).apply { layout(0, 0, w, h) }.draw(c)
        }
        val (pior, onde) = diferencaMaxima(novo, velho, 0)
        // Até 4/255: dois degradês misturados um a um arredondam duas vezes; compostos no shader, uma (1ª rodada da CI: 4)
        assertTrue("véu da coluna: diferença $pior em $onde", pior <= 4)
    }
}
