package br.paulo.tvlauncher.home

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.widget.ImageView
import br.paulo.tvlauncher.image.Images

/**
 * Pinta a foto de um ImageView como um retângulo arredondado, sem recorte (10/12/2026).
 *
 * Por quê: clipToOutline em cada card de uma grade é um recorte arredondado na GPU a cada quadro; medido na Sala (Séries,
 * v494255) era o maior gasto da rolagem ("Slow issue draw commands" 24-31 com ele, 6-7 sem). Como: a foto vira o pincel
 * (BitmapShader) de um único drawRoundRect, na mesma posição em que o ImageView a desenharia (o tamanho em que o
 * drawable foi posto, depois a matriz do scaleType, depois o padding). Mesma cara, um desenho só.
 * Quem usa: [CapaCartao] (pôsteres de Filmes/Séries) e [BannerArredondado] (cartões de "Todos os apps").
 */
class PincelArredondado {
    private val pinta = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private var fotoDoPincel: Bitmap? = null   // o pincel só é refeito quando a foto troca
    private val matriz = Matrix()

    /**
     * Desenha a foto de [v] arredondada com [raioPx] e devolve true. Devolve false (sem desenhar nada) quando o drawable
     * não é uma foto (ícone vetorial, degradê) ou não tem tamanho: aí quem chama usa o desenho normal do ImageView.
     */
    fun desenhar(v: ImageView, c: Canvas, raioPx: Float): Boolean {
        val d = v.drawable as? BitmapDrawable ?: return false
        val foto = d.bitmap ?: return false
        if (foto.isRecycled || foto.width <= 0 || foto.height <= 0) return false
        val caixa = d.bounds
        if (caixa.width() <= 0 || caixa.height() <= 0) return false
        if (fotoDoPincel !== foto) { pinta.shader = BitmapShader(foto, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP); fotoDoPincel = foto }
        // Pixels da foto -> a caixa em que o ImageView pôs o drawable (CENTER_CROP: o tamanho dele; FIT_XY: o da view)
        // -> a matriz do scaleType -> o padding. É o mesmo caminho do ImageView.onDraw.
        matriz.setScale(caixa.width() / foto.width.toFloat(), caixa.height() / foto.height.toFloat())
        matriz.postTranslate(caixa.left.toFloat(), caixa.top.toFloat())
        matriz.postConcat(v.imageMatrix)
        matriz.postTranslate(v.paddingLeft.toFloat(), v.paddingTop.toFloat())
        pinta.shader.setLocalMatrix(matriz)
        pinta.alpha = d.alpha
        c.drawRoundRect(0f, 0f, v.width.toFloat(), v.height.toFloat(), raioPx, raioPx, pinta)
        return true
    }

    companion object {
        /**
         * Assa a capa FORA da tela (padrão desde 10/12/2026; capa_pincel desliga): devolve um bitmap [w]x[h] com a [foto] em CENTER_CROP
         * e os cantos com [raioPx] já transparentes, para o card só copiar a cada quadro (sem pincel nem recorte).
         * Por quê: assando na thread da tela (1ª versão, #1920) a Sala mediu 40-43% de quadros lentos em Séries, com 26
         * lentos só na thread da tela: cada card reaproveitado na rolagem assava de novo ali. Aqui roda na fila de fundo
         * que já baixa e decodifica o pôster (PlayerLogos), e o resultado vai para o ImageCache. Não recicla [foto].
         */
        fun assarCentroCortado(origem: String, foto: Bitmap, w: Int, h: Int, raioPx: Float): Bitmap {
            val alvo = Images.create(origem, w, h, Bitmap.Config.ARGB_8888)
            val esc = maxOf(w / foto.width.toFloat(), h / foto.height.toFloat())
            val m = Matrix().apply {
                setScale(esc, esc)
                postTranslate((w - foto.width * esc) / 2f, (h - foto.height * esc) / 2f)
            }
            val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                shader = BitmapShader(foto, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).also { it.setLocalMatrix(m) }
            }
            Canvas(alvo).drawRoundRect(0f, 0f, w.toFloat(), h.toFloat(), raioPx, raioPx, p)
            alvo.prepareToDraw()
            return alvo
        }
    }
}

/**
 * ImageView de cartão com a foto arredondada por [PincelArredondado], sem clipToOutline (10/12/2026, "Todos os apps").
 * Com algo que não é foto (o ícone do app enquanto o banner não chega) desenha normal: o ícone fica no meio, com folga,
 * e não encosta nos cantos.
 */
class BannerArredondado(ctx: android.content.Context, private val raioPx: Float) : ImageView(ctx) {
    private val pincel = PincelArredondado()
    override fun onDraw(c: Canvas) {
        if (!pincel.desenhar(this, c, raioPx)) super.onDraw(c)
    }
}
