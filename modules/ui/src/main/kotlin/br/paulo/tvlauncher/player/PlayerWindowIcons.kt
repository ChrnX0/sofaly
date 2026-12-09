package br.paulo.tvlauncher.player

import br.paulo.tvlauncher.Estilo

/** Texto de janela (Estilo.lista) com um ícone desenhado na frente, como o olho riscado de "Mostrar ocultas". */
object JanelaIcones {
    fun comIcone(ctx: android.content.Context, tipo: IconePlayer.Tipo, texto: String): CharSequence {
        val lado = (20 * ctx.resources.displayMetrics.density).toInt()
        val d = IconePlayer(tipo, Estilo.TEXTO).apply { setBounds(0, 0, lado, lado) }
        return android.text.SpannableString("\u00A0  $texto").apply {
            setSpan(android.text.style.ImageSpan(d, android.text.style.DynamicDrawableSpan.ALIGN_BOTTOM), 0, 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }
}
