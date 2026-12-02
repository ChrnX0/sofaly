package br.paulo.tvlauncher.image

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.drawable.Drawable
import java.io.InputStream

/**
 * A única porta para criar bitmaps no app (refatoração G, etapa de imagens, 27/11/2026). Hoje só repassa para o
 * Android e anota no [ImageLedger] de onde veio a imagem ([origin] = pasta/arquivo, ex. "home/Fundos"); o teste
 * `ImagesGateTest` recusa `BitmapFactory.decode*`, `Bitmap.createBitmap` etc. fora desta pasta. Assim a régua mede
 * quem ocupa memória e, nas próximas partes, o corte de tamanho entra num lugar só.
 */
object Images {
    private fun t(origin: String, b: Bitmap?): Bitmap? = ImageLedger.track(origin, b)
    private fun n(origin: String, b: Bitmap): Bitmap { ImageLedger.track(origin, b); return b }

    fun decodeFile(origin: String, path: String): Bitmap? = t(origin, BitmapFactory.decodeFile(path))
    fun decodeFile(origin: String, path: String, opts: BitmapFactory.Options?): Bitmap? = t(origin, BitmapFactory.decodeFile(path, opts))
    fun decodeStream(origin: String, input: InputStream?): Bitmap? = t(origin, BitmapFactory.decodeStream(input))
    fun decodeStream(origin: String, input: InputStream?, pad: Rect?, opts: BitmapFactory.Options?): Bitmap? =
        t(origin, BitmapFactory.decodeStream(input, pad, opts))
    fun decodeByteArray(origin: String, data: ByteArray, offset: Int, length: Int): Bitmap? =
        t(origin, BitmapFactory.decodeByteArray(data, offset, length))
    fun decodeByteArray(origin: String, data: ByteArray, offset: Int, length: Int, opts: BitmapFactory.Options?): Bitmap? =
        t(origin, BitmapFactory.decodeByteArray(data, offset, length, opts))

    /**
     * Lê só o tamanho, escolhe o fator em potência de 2 com [SampleSize] ([mode], alvo [targetW]x[targetH], teto
     * [maxLongSide]) e decodifica já reduzido, pelo caminho anotado (o [ImageLedger] conta). [accept] recebe o tamanho
     * lido (-1 ou 0 se não abriu) e pode recusar antes de gastar memória: devolve null. [config] null = padrão (ARGB_8888).
     *
     * [exactTarget]: além da potência de 2, o próprio decodificador encolhe até o alvo exato (inDensity/inTargetDensity,
     * ver [SampleSize.exactScale]). A potência de 2 deixa até quase 2x por lado (até ~4x a memória); assim o bitmap que
     * fica guardado tem o tamanho que a tela usa. Sempre ARGB_8888 (sem RGB_565 aqui) e a densidade do bitmap volta à
     * padrão, para desenhar igual a um bitmap decodificado sem escala. Só para quem tem um alvo fixo conhecido.
     */
    fun decodeSized(origin: String, data: ByteArray, mode: SampleSize.Mode, targetW: Int, targetH: Int = targetW,
                    maxLongSide: Int = Int.MAX_VALUE, exactTarget: Boolean = false, config: Bitmap.Config? = null,
                    accept: (Int, Int) -> Boolean = { _, _ -> true }): Bitmap? =
        sized(origin, mode, targetW, targetH, maxLongSide, exactTarget, config, accept) { o -> BitmapFactory.decodeByteArray(data, 0, data.size, o) }

    fun decodeSized(origin: String, path: String, mode: SampleSize.Mode, targetW: Int, targetH: Int = targetW,
                    maxLongSide: Int = Int.MAX_VALUE, exactTarget: Boolean = false, config: Bitmap.Config? = null,
                    accept: (Int, Int) -> Boolean = { _, _ -> true }): Bitmap? =
        sized(origin, mode, targetW, targetH, maxLongSide, exactTarget, config, accept) { o -> BitmapFactory.decodeFile(path, o) }

    /** De um fluxo que se abre duas vezes ([open], fechado aqui): uma para o tamanho, outra para a imagem. Null = não abriu. */
    fun decodeSized(origin: String, open: () -> InputStream?, mode: SampleSize.Mode, targetW: Int, targetH: Int = targetW,
                    maxLongSide: Int = Int.MAX_VALUE, exactTarget: Boolean = false, config: Bitmap.Config? = null,
                    accept: (Int, Int) -> Boolean = { _, _ -> true }): Bitmap? =
        sized(origin, mode, targetW, targetH, maxLongSide, exactTarget, config, accept) { o -> open()?.use { BitmapFactory.decodeStream(it, null, o) } }

    private inline fun sized(origin: String, mode: SampleSize.Mode, targetW: Int, targetH: Int, maxLongSide: Int, exactTarget: Boolean,
                             config: Bitmap.Config?, accept: (Int, Int) -> Boolean, decode: (BitmapFactory.Options) -> Bitmap?): Bitmap? {
        require(!exactTarget || config == null) { "exactTarget fica em ARGB_8888" }
        val limites = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        t(origin, decode(limites))
        val w = limites.outWidth; val h = limites.outHeight
        if (!accept(w, h)) return null
        val amostra = SampleSize.of(w, h, targetW, targetH, mode, maxLongSide)
        val escala = if (exactTarget) SampleSize.exactScale(w, h, targetW, targetH, mode, amostra) else null
        val b = decode(BitmapFactory.Options().apply {
            inSampleSize = amostra
            if (config != null) inPreferredConfig = config
            if (escala != null) { inScaled = true; inDensity = escala.first; inTargetDensity = escala.second }
        }) ?: return null
        // inTargetDensity vira a densidade do bitmap e mudaria o tamanho ao desenhar: volta à padrão (a de qualquer bitmap novo).
        if (escala != null) b.density = densidadePadrao()
        return t(origin, b)
    }

    /**
     * A densidade que um bitmap recebe ao nascer (Bitmap.getDefaultDensity é escondida): lida de um 1x1 descartado, a
     * cada vez (o sistema a troca quando a configuração da tela muda; o 1x1 não custa nada perto de uma decodificação).
     */
    private fun densidadePadrao(): Int {
        val b = Bitmap.createBitmap(1, 1, Bitmap.Config.ALPHA_8)
        return b.density.also { b.recycle() }
    }

    fun create(origin: String, width: Int, height: Int, config: Bitmap.Config): Bitmap = n(origin, Bitmap.createBitmap(width, height, config))
    fun create(origin: String, colors: IntArray, width: Int, height: Int, config: Bitmap.Config): Bitmap =
        n(origin, Bitmap.createBitmap(colors, width, height, config))
    fun create(origin: String, src: Bitmap, x: Int, y: Int, width: Int, height: Int): Bitmap =
        n(origin, Bitmap.createBitmap(src, x, y, width, height))
    fun create(origin: String, src: Bitmap, x: Int, y: Int, width: Int, height: Int, m: Matrix?, filter: Boolean): Bitmap =
        n(origin, Bitmap.createBitmap(src, x, y, width, height, m, filter))
    fun scaled(origin: String, src: Bitmap, width: Int, height: Int, filter: Boolean): Bitmap =
        n(origin, Bitmap.createScaledBitmap(src, width, height, filter))
    fun copy(origin: String, src: Bitmap, config: Bitmap.Config, mutable: Boolean): Bitmap? = t(origin, src.copy(config, mutable))

    fun decodeDrawable(origin: String, source: ImageDecoder.Source, listener: ImageDecoder.OnHeaderDecodedListener): Drawable =
        ImageLedger.trackDrawable(origin, ImageDecoder.decodeDrawable(source, listener))
}
