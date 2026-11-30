package br.paulo.tvlauncher.image

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable

/**
 * Degradê de tela cheia pintado uma vez numa fita de 256 pixels e esticado com filtro (30/11/2026, otimização geral).
 *
 * Porquê: no Mali-G31 da TV um GradientDrawable que cobre a tela custa ~15 ms de placa de vídeo POR QUADRO (o degradê
 * é calculado em cada pixel); a mesma fita esticada custa quase nada e dá o mesmo desenho (mesma ideia das Fileiras,
 * #699: 61 -> 29 ms). Use no lugar de `GradientDrawable(orientação, cores)` em véus grandes.
 * [origem] = "área/Arquivo" de quem chama, para o relatório de imagens (`EXTRAS --es o leveza`) culpar o arquivo certo.
 */
object BakedGradient {
    internal const val PASSOS = 256

    fun of(origem: String, res: Resources, orientacao: GradientDrawable.Orientation, cores: IntArray): Drawable {
        val deitado = orientacao == GradientDrawable.Orientation.LEFT_RIGHT || orientacao == GradientDrawable.Orientation.RIGHT_LEFT
        val b = Images.create(origem, if (deitado) PASSOS else 1, if (deitado) 1 else PASSOS, Bitmap.Config.ARGB_8888)
        GradientDrawable(orientacao, cores).apply { setBounds(0, 0, b.width, b.height) }.draw(Canvas(b))
        return BitmapDrawable(res, b).apply { isFilterBitmap = true }
    }
}
