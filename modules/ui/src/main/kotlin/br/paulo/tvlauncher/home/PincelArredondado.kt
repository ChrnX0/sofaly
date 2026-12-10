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

    // Modo "assado" (A/B, 10/12/2026): a foto arredondada é pintada UMA vez num bitmap do tamanho da view e depois só
    // copiada a cada quadro. Por quê: na Sala (Séries, v494333, mesmo dia) o pincel ficou no meio: 22% de quadros
    // lentos contra 13% sem cantos e 27% com o recorte antigo. Se o custo que sobra é o retângulo arredondado com
    // pincel (borda suavizada + amostragem da foto em outra escala a cada quadro), o assado deve chegar perto do "sem
    // cantos". Custa um bitmap por card visível (~220x330 px, ~290 KB; 20-30 cards na grade = 6-9 MB no :player).
    private var assada: Bitmap? = null
    private var fotoDaAssada: Bitmap? = null
    private val matrizDaAssada = Matrix()
    private var raioDaAssada = -1f
    private val copia = Paint(Paint.FILTER_BITMAP_FLAG)

    /**
     * Desenha a foto de [v] arredondada com [raioPx] e devolve true. Devolve false (sem desenhar nada) quando o drawable
     * não é uma foto (ícone vetorial, degradê) ou não tem tamanho: aí quem chama usa o desenho normal do ImageView.
     */
    fun desenhar(v: ImageView, c: Canvas, raioPx: Float, assar: Boolean = false): Boolean {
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
        // Foto já na placa (Bitmap HARDWARE, chave capa_na_placa) não pode ser pintada num Canvas de software: aí fica o pincel.
        if (assar && v.width > 0 && v.height > 0 && foto.config != Bitmap.Config.HARDWARE) {
            val pronta = assada?.takeIf {
                it.width == v.width && it.height == v.height && fotoDaAssada === foto && raioDaAssada == raioPx && matrizDaAssada == matriz
            } ?: assarAgora(v.width, v.height, raioPx, foto)
            copia.alpha = d.alpha
            c.drawBitmap(pronta, 0f, 0f, copia)
            return true
        }
        pinta.alpha = d.alpha
        c.drawRoundRect(0f, 0f, v.width.toFloat(), v.height.toFloat(), raioPx, raioPx, pinta)
        return true
    }

    // Pinta a foto arredondada no bitmap do tamanho da view (reaproveita o bitmap se o tamanho não mudou). Não recicla o
    // anterior: o quadro em voo ainda pode estar desenhando com ele; o coletor solta.
    private fun assarAgora(w: Int, h: Int, raioPx: Float, foto: Bitmap): Bitmap {
        val alvo = assada?.takeIf { it.width == w && it.height == h && it.isMutable }
            ?: Images.create("home/PincelArredondado", w, h, Bitmap.Config.ARGB_8888)
        alvo.eraseColor(0)
        pinta.alpha = 255
        Canvas(alvo).drawRoundRect(0f, 0f, w.toFloat(), h.toFloat(), raioPx, raioPx, pinta)
        alvo.prepareToDraw()
        assada = alvo; fotoDaAssada = foto; raioDaAssada = raioPx; matrizDaAssada.set(matriz)
        return alvo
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
