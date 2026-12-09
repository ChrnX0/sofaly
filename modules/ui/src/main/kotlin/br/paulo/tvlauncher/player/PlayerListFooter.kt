package br.paulo.tvlauncher.player

import android.view.View
import android.view.ViewGroup

/**
 * O pé da ficha do canal (24/11/2026, Paulo viu na Sala o "DEPOIS" cortado ao meio): "DEPOIS" e os programas a seguir.
 * Tudo que aparece aparece inteiro: o que não cabe some em vez de sair cortado; um "DEPOIS" sem nenhum programa embaixo
 * também some. (A dica de teclas que dividia este espaço saiu em 26/11/2026; a conta dela saiu em 30/11/2026.)
 */
class RodapeFicha(ctx: android.content.Context) : ViewGroup(ctx) {
    private val topo = mutableListOf<View>()

        fun trocarTopo(novos: List<View>) { topo.forEach { removeView(it) }; topo.clear(); novos.forEach { topo += it; addView(it) } }

    override fun onMeasure(larguraSpec: Int, alturaSpec: Int) {
        val l = View.MeasureSpec.getSize(larguraSpec)
        val largura = View.MeasureSpec.makeMeasureSpec(l - paddingLeft - paddingRight, View.MeasureSpec.EXACTLY)
        val livre = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        for (i in 0 until childCount) getChildAt(i).measure(largura, livre)
        val h = if (View.MeasureSpec.getMode(alturaSpec) == View.MeasureSpec.UNSPECIFIED) Int.MAX_VALUE / 4
            else View.MeasureSpec.getSize(alturaSpec) - paddingTop - paddingBottom
        val nTopo = RodapeConta.escolher(topo.map { it.measuredHeight }, h)
        topo.forEachIndexed { i, v -> v.visibility = if (i < nTopo) View.VISIBLE else View.GONE }
        setMeasuredDimension(l, View.MeasureSpec.getSize(alturaSpec))
    }

    override fun onLayout(mudou: Boolean, e: Int, t: Int, d: Int, b: Int) {
        var y = paddingTop
        for (v in topo) if (v.visibility == View.VISIBLE) { v.layout(paddingLeft, y, paddingLeft + v.measuredWidth, y + v.measuredHeight); y += v.measuredHeight }
    }
}

/** A conta do [RodapeFicha], pura (teste JVM). */
object RodapeConta {
    /** Quantos do topo (rótulo + programas) cabem inteiros em `h` px. O rótulo sozinho não serve: 0. */
    fun escolher(topo: List<Int>, h: Int): Int {
        var soma = 0; var n = 0
        for (a in topo) { if (soma + a > h) break; soma += a; n++ }
        return if (n <= 1) 0 else n
    }
}
