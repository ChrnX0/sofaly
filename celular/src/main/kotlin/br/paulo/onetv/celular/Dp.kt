package br.paulo.onetv.celular

import android.content.Context

/**
 * A ÚNICA conta de dp -> pixels do app do celular (15/12/2026). O celular não enxerga o `:ui` da TV, então tem a sua,
 * mas igual: densidade vezes v, mais 0,5, truncado (o arredondamento que o Android usa ao ler uma dimensão do XML).
 * [Visual.dp] e os `dp` locais das telas só chamam [px]; `DpCelularTest` reprova outra conta de densidade fora daqui.
 */
object Dp {
    fun px(ctx: Context, v: Int): Int = (v * ctx.resources.displayMetrics.density + 0.5f).toInt()
}
