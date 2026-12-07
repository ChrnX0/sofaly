package br.paulo.tvlauncher.home

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF

/**
 * Ícone vetorial parado guardado numa imagem (07/12/2026, fluidez da HOME na Sala).
 *
 * Porquê: na TV cada quadro da HOME custa ~7 ms fixos na RenderThread, até quando só um ícone de 44x44 px muda (Perfetto
 * de 02/12). Um traço (drawPath) não fica pronto na placa de vídeo de um quadro para o outro: a cada quadro ela o refaz do
 * zero (um passe a mais no atlas de traços, ou estêncil e cobertura nos maiores). A HOME desenha ~18 traços por quadro
 * (HomeDesenhoInventarioTest), quase todos de ícones parados: o trilho dos mundos e os ícones dos cards.
 * Como: o ícone parado é desenhado uma vez numa imagem com o DOBRO do tamanho e mipmaps, e cada quadro só cola a imagem
 * (uma textura). O dobro com mipmaps deixa o ícone nítido também quando a view cresce (o zoom do foco, até 1,3x, e o voo
 * do ícone do trilho), sem o borrão de uma camada (setLayerType), que é desenhada no tamanho da view.
 * Quando: só em canvas da placa de vídeo (no de software, como o dos testes de tela, desenhar os traços já é barato) e
 * com a peça "icones_cache" ligada (HomeDrawDebug; `home_pecas --es desligar icones_cache` volta ao jeito antigo).
 * Quem usa passa um [estado] que muda sempre que a cara do ícone muda (cor, alpha, filtro...): outro estado refaz a imagem.
 */
class StaticVectorCache(private val origin: String) {
    private var imagem: Bitmap? = null
    private var estadoGuardado = 0
    private val pintura = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val destino = RectF()

    /** Quantas vezes a imagem foi feita (testes). */
    var refeitas = 0
        private set

    /**
     * Desenha o ícone a partir da imagem guardada (feita agora se faltar ou se o [estado] ou o tamanho mudou) e devolve
     * true; devolve false quando o cache não vale aqui, e então quem chama desenha os traços como sempre. [desenhar]
     * pinta o ícone nos limites [b], no sistema de coordenadas do canvas recebido.
     */
    fun draw(c: Canvas, b: Rect, estado: Int, desenhar: (Canvas) -> Unit): Boolean {
        if (!valeAqui(c) || b.isEmpty) return false
        val w = b.width() * ESCALA; val h = b.height() * ESCALA
        if (w.toLong() * h > MAX_PX) return false
        var m = imagem
        if (m == null || m.width != w || m.height != h || estado != estadoGuardado) {
            // A imagem antiga não é reciclada: a lista de desenho de um quadro já gravado ainda pode apontar para ela.
            m = br.paulo.tvlauncher.image.Images.create(origin, w, h, Bitmap.Config.ARGB_8888)
            m.setHasMipMap(true)
            val cc = Canvas(m)
            cc.scale(ESCALA.toFloat(), ESCALA.toFloat())
            cc.translate(-b.left.toFloat(), -b.top.toFloat())
            desenhar(cc)
            imagem = m; estadoGuardado = estado; refeitas++
        }
        destino.set(b)
        c.drawBitmap(m, null, destino, pintura)
        return true
    }

    private fun valeAqui(c: Canvas) = (forcar || c.isHardwareAccelerated) && PECA !in HomeDrawDebug.desligadas

    companion object {
        /** A peça do HomeDrawDebug que liga isto (ligada por padrão; desligar volta aos traços em todo quadro). */
        const val PECA = "icones_cache"
        /** A imagem tem o dobro do tamanho do ícone (ver a nota da classe). */
        const val ESCALA = 2
        /** Ícone grande demais não vira imagem (memória): 256x256 px já no dobro. */
        private const val MAX_PX = 512L * 512L
        /** Testes: usa o cache também num canvas de software. */
        @JvmStatic @Volatile var forcar = false
    }
}
