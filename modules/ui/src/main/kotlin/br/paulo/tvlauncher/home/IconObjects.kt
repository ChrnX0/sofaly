package br.paulo.tvlauncher.home

import android.graphics.Canvas
import android.graphics.Path
import android.graphics.RectF
import android.graphics.LinearGradient
import android.graphics.Shader
import br.paulo.tvlauncher.DesignTokens
import br.paulo.tvlauncher.home.IconeCruz.Tipo

/**
 * O estilo Objeto de [IconeCruz] (quadro de 120 x 100): cada tipo ilustrado em código, cheio e com degradê.
 * Separado de IconesCruz.kt na fase 5 da refatoração G (09/12/2026), sem mudar nenhum desenho.
 */

// Laranja da marca nos desenhos dos ícones: vem do token (design/tokens.json), não de um número solto.
private val LARANJA: Long = DesignTokens.ORANGE.toLong() and 0xFFFFFFFFL
private fun IconeCruz.cor(v: Long) = v.toInt()
private fun IconeCruz.vert(a: Long, b: Long, y0: Float, y1: Float) { cheio.shader = LinearGradient(0f, y0, 0f, y1, cor(a), cor(b), Shader.TileMode.CLAMP) }
private fun IconeCruz.solido(v: Long, alfa: Float = 1f) { cheio.shader = null; cheio.color = cor(v); cheio.alpha = (alfa * 255).toInt() }
private fun IconeCruz.rr(c: Canvas, x: Float, y: Float, w: Float, h: Float, raio: Float) { r.set(x, y, x + w, y + h); c.drawRoundRect(r, raio, raio, cheio) }
private fun IconeCruz.linha(c: Canvas, cor: Long, larg: Float, vararg xy: Float) {
    traco.shader = null; traco.color = cor(cor); traco.strokeWidth = larg
    var i = 0
    while (i + 3 < xy.size) { c.drawLine(xy[i], xy[i + 1], xy[i + 2], xy[i + 3], traco); i += 4 }
}
private fun IconeCruz.play(c: Canvas, x: Float, y: Float, alt: Float, larg: Float) {
    solido(0xFFFFFFFF); p.reset(); p.moveTo(x, y); p.lineTo(x, y + alt); p.lineTo(x + larg, y + alt / 2); p.close(); c.drawPath(p, cheio)
}

internal fun IconeCruz.objeto(c: Canvas) {
    when (tipo) {
        Tipo.ASSISTIR, Tipo.TV -> tv(c)
        Tipo.JOGAR, Tipo.JOGOS, Tipo.CENTRAL -> controle(c)
        Tipo.OUVIR -> fone(c)
        Tipo.CONTINUAR -> continuar(c)
        Tipo.SERIES -> series(c)
        Tipo.FILMES -> claquete(c)
        Tipo.REDE -> usb(c)
        Tipo.ADDONS, Tipo.PLUGIN -> peca(c)
        Tipo.RADIO -> radio(c)
        Tipo.PODCASTS -> microfone(c)
        Tipo.SOFA -> sofa(c)
        Tipo.APLICATIVOS, Tipo.TODOS_APPS -> quadradinhos(c)
        Tipo.DORMIR -> lua(c)
        // Ferramentas (21/11/2026): objetos cheios como os dos mundos (na Sala o traço fino destoava da TV e do controle).
        Tipo.FERRAMENTAS -> caixaFerramentas(c)
        Tipo.DESPERTADOR -> despertador(c)
        Tipo.CASA -> casa(c)
        Tipo.CLIMA -> solNuvem(c)
        Tipo.AJUSTE -> controles(c)
        Tipo.CONFIG, Tipo.AJUDA -> engrenagem(c)
        Tipo.NAVEGADOR -> controles(c)
        Tipo.PAINEL -> interruptores(c)
    }
    cheio.shader = null; cheio.alpha = 255
}

private fun IconeCruz.caixaFerramentas(c: Canvas) {
    // chave inglesa laranja cruzada com uma chave de fenda
    c.save(); c.rotate(-40f, 60f, 52f)
    vert(0xFF9AA3B5, 0xFF5B6272, 14f, 90f); rr(c, 54f, 30f, 12f, 62f, 5f)          // cabo da fenda
    solido(0xFF2E3340); rr(c, 57f, 8f, 6f, 26f, 2f)
    c.restore()
    c.save(); c.rotate(40f, 60f, 52f)
    vert(0xFFFFA36B, 0xFFE0581F, 10f, 92f); rr(c, 53f, 34f, 14f, 58f, 7f)           // cabo da chave
    c.drawCircle(60f, 26f, 17f, cheio)
    solido(0xFF141821); rr(c, 54f, 6f, 12f, 22f, 3f)                               // boca
    solido(0xFFFFFFFF, .18f); rr(c, 55f, 38f, 4f, 48f, 2f)
    c.restore()
}

private fun IconeCruz.despertador(c: Canvas) {
    linha(c, 0xFF8A6A3A, 5f, 36f, 86f, 30f, 94f, 84f, 86f, 90f, 94f)                    // pés
    vert(0xFFFFD27A, 0xFFE09A2E, 6f, 30f)
    c.drawArc(r.apply { set(16f, 8f, 46f, 38f) }, 180f, 180f, true, cheio)          // sinos
    c.drawArc(r.apply { set(74f, 8f, 104f, 38f) }, 180f, 180f, true, cheio)
    vert(0xFFFFC15E, 0xFFD2721F, 16f, 92f); c.drawCircle(60f, 56f, 36f, cheio)        // corpo
    solido(0xFFFFF6E6); c.drawCircle(60f, 56f, 28f, cheio)                           // mostrador
    linha(c, 0xFF2E2A26, 4.5f, 60f, 56f, 60f, 38f)
    linha(c, LARANJA, 4f, 60f, 56f, 73f, 63f)
    solido(0xFF2E2A26); c.drawCircle(60f, 56f, 4f, cheio)
}

private fun IconeCruz.casa(c: Canvas) {
    vert(0xFFFFF1DE, 0xFFE9CFAE, 44f, 92f); rr(c, 24f, 44f, 72f, 48f, 6f)           // paredes
    vert(0xFFFF8A4C, 0xFFD04F16, 8f, 52f)
    p.reset(); p.moveTo(60f, 8f); p.lineTo(110f, 50f); p.lineTo(100f, 56f); p.lineTo(60f, 22f); p.lineTo(20f, 56f); p.lineTo(10f, 50f); p.close()
    c.drawPath(p, cheio)                                                              // telhado
    solido(0xFF9A4A22); rr(c, 80f, 16f, 10f, 22f, 2f)                                 // chaminé
    vert(0xFF6B4630, 0xFF4A2E1E, 62f, 92f); rr(c, 50f, 62f, 20f, 30f, 4f)           // porta
    solido(0xFFFFD166); rr(c, 30f, 56f, 14f, 14f, 3f); rr(c, 76f, 56f, 14f, 14f, 3f) // janelas acesas
}

private fun IconeCruz.solNuvem(c: Canvas) {
    solido(0xFFFFC94A); for (k in 0 until 8) { c.save(); c.rotate(k * 45f, 46f, 40f); rr(c, 43f, 6f, 6f, 12f, 3f); c.restore() }
    vert(0xFFFFE07A, 0xFFF39A2B, 18f, 62f); c.drawCircle(46f, 40f, 21f, cheio)        // sol
    vert(0xFFFFFFFF, 0xFFC9D6E6, 46f, 92f)
    c.drawCircle(58f, 66f, 20f, cheio); c.drawCircle(82f, 60f, 22f, cheio); c.drawCircle(100f, 74f, 15f, cheio)
    rr(c, 40f, 66f, 72f, 26f, 13f)                                                    // nuvem
}

private fun IconeCruz.controles(c: Canvas) {
    vert(0xFF4A5060, 0xFF22252E, 10f, 92f); rr(c, 10f, 10f, 100f, 82f, 14f)          // placa
    solido(0xFFFFFFFF, .08f); rr(c, 10f, 10f, 100f, 24f, 12f)
    val ys = floatArrayOf(30f, 51f, 72f); val xs = floatArrayOf(72f, 40f, 84f)
    for (i in 0..2) {
        solido(0xFF14161C); rr(c, 24f, ys[i] - 3f, 72f, 6f, 3f)
        solido(LARANJA); rr(c, 24f, ys[i] - 3f, xs[i] - 24f, 6f, 3f)
        vert(0xFFFFFFFF, 0xFFD8DCE4, ys[i] - 8f, ys[i] + 8f); c.drawCircle(xs[i], ys[i], 8f, cheio)
    }
}

/** Painel rápido: dois interruptores, um ligado (verde-água, bolinha à direita) e um desligado. */
private fun IconeCruz.interruptores(c: Canvas) {
    vert(0xFF7FD9C6, 0xFF2F8F7C, 14f, 46f); rr(c, 14f, 14f, 92f, 32f, 16f)
    solido(0xFFFFFFFF, .16f); rr(c, 18f, 17f, 84f, 10f, 5f)
    solido(0xFFFFFFFF); c.drawCircle(90f, 30f, 12f, cheio)
    vert(0xFF5A606E, 0xFF2A2E37, 56f, 88f); rr(c, 14f, 56f, 92f, 32f, 16f)
    solido(0xFFFFFFFF, .08f); rr(c, 18f, 59f, 84f, 10f, 5f)
    solido(0xFFC9CED8); c.drawCircle(30f, 72f, 12f, cheio)
}

private fun IconeCruz.engrenagem(c: Canvas) {
    vert(0xFFC9CED8, 0xFF6E7585, 8f, 94f)
    for (k in 0 until 8) { c.save(); c.rotate(k * 45f, 60f, 51f); rr(c, 52f, 6f, 16f, 18f, 4f); c.restore() }
    c.drawCircle(60f, 51f, 34f, cheio)
    solido(0xFFFFFFFF, .18f); c.drawCircle(60f, 45f, 26f, cheio)
    vert(0xFFFF9A5C, 0xFFD9561C, 37f, 65f); c.drawCircle(60f, 51f, 14f, cheio)
    solido(0xFF1C1F26); c.drawCircle(60f, 51f, 6f, cheio)
}

private fun IconeCruz.tv(c: Canvas) {
    linha(c, 0xFF8A8F9C, 3f, 44f, 8f, 58f, 22f, 78f, 8f, 64f, 22f)
    vert(0xFF555B69, 0xFF23262E, 20f, 84f); rr(c, 12f, 20f, 96f, 64f, 13f)
    cheio.shader = LinearGradient(20f, 28f, 84f, 76f, cor(0xFF3B6EA8), cor(0xFFE0874A), Shader.TileMode.CLAMP); rr(c, 20f, 28f, 64f, 48f, 8f)
    solido(0xFFFFFFFF, .1f); rr(c, 20f, 28f, 64f, 14f, 7f)
    play(c, 45f, 41f, 22f, 18f)
    solido(LARANJA); c.drawCircle(96f, 38f, 4.5f, cheio)
    solido(0xFF6B707C); c.drawCircle(96f, 52f, 4.5f, cheio); rr(c, 89f, 62f, 14f, 3f, 1.5f); rr(c, 89f, 69f, 14f, 3f, 1.5f)
    linha(c, 0xFF3A3E48, 5f, 30f, 85f, 24f, 95f, 90f, 85f, 96f, 95f)
}

private fun IconeCruz.controle(c: Canvas) {
    vert(0xFF7A83F0, 0xFF3A3F9E, 28f, 90f)
    p.reset(); p.moveTo(30f, 28f); p.lineTo(90f, 28f); p.cubicTo(106f, 28f, 114f, 42f, 116f, 60f); p.cubicTo(118f, 80f, 108f, 90f, 98f, 86f)
    p.cubicTo(90f, 83f, 86f, 72f, 78f, 70f); p.lineTo(42f, 70f); p.cubicTo(34f, 72f, 30f, 83f, 22f, 86f); p.cubicTo(12f, 90f, 2f, 80f, 4f, 60f)
    p.cubicTo(6f, 42f, 14f, 28f, 30f, 28f); p.close(); c.drawPath(p, cheio)
    solido(0xFFFFFFFF, .13f)
    p.reset(); p.moveTo(30f, 32f); p.lineTo(90f, 32f); p.cubicTo(100f, 32f, 106f, 38f, 109f, 46f); p.lineTo(11f, 46f); p.cubicTo(14f, 38f, 20f, 32f, 30f, 32f); p.close(); c.drawPath(p, cheio)
    solido(0xFF1E2150); rr(c, 28f, 44f, 8f, 24f, 1f); rr(c, 20f, 52f, 24f, 8f, 1f)
    solido(LARANJA); c.drawCircle(86f, 46f, 5f, cheio)
    solido(0xFFFFD166); c.drawCircle(96f, 56f, 5f, cheio)
    solido(0xFF7DD3C0); c.drawCircle(76f, 56f, 5f, cheio)
    solido(0xFFE8ECFF); c.drawCircle(86f, 66f, 5f, cheio)
}

private fun IconeCruz.fone(c: Canvas) {
    traco.shader = null; traco.color = cor(0xFF2C3036); traco.strokeWidth = 10f
    r.set(24f, 16f, 96f, 88f); c.drawArc(r, 180f, 180f, false, traco); c.drawLine(24f, 52f, 24f, 62f, traco); c.drawLine(96f, 52f, 96f, 62f, traco)
    traco.color = cor(0xFF5A616C); traco.strokeWidth = 3f; c.drawArc(r, 180f, 180f, false, traco)
    vert(0xFF45BDB1, 0xFF1D6E68, 54f, 92f); rr(c, 10f, 54f, 28f, 38f, 12f); rr(c, 82f, 54f, 28f, 38f, 12f)
    solido(0xFF22262C); rr(c, 33f, 58f, 9f, 30f, 4.5f); rr(c, 78f, 58f, 9f, 30f, 4.5f)
    solido(0xFFFFFFFF, .28f); rr(c, 15f, 59f, 6f, 16f, 3f); rr(c, 87f, 59f, 6f, 16f, 3f)
}

private fun IconeCruz.continuar(c: Canvas) {
    solido(0xFF2A2420); c.drawCircle(60f, 50f, 40f, cheio)
    traco.shader = null; traco.strokeWidth = 7f; traco.color = cor(0xFF3A322D); c.drawCircle(60f, 50f, 40f, traco)
    traco.color = cor(LARANJA); r.set(20f, 10f, 100f, 90f); c.drawArc(r, -90f, 223f, false, traco)   // 62% assistido
    vert(0xFFFF8A55, 0xFFD4501B, 23f, 77f); c.drawCircle(60f, 50f, 27f, cheio)
    play(c, 54f, 38f, 24f, 19f)
}

private fun IconeCruz.series(c: Canvas) {
    solido(0xFF2F3440); rr(c, 30f, 12f, 78f, 54f, 10f)
    solido(0xFF4A5060); rr(c, 12f, 26f, 82f, 60f, 11f)
    vert(0xFF1F7480, 0xFF0D2B32, 33f, 79f); rr(c, 19f, 33f, 68f, 46f, 7f)
    play(c, 46f, 45f, 22f, 18f)
    solido(LARANJA); rr(c, 70f, 74f, 40f, 20f, 10f)
    solido(0xFF1A0D06); for (i in 0..2) c.drawCircle(80f + i * 10f, 84f, 2.6f, cheio)   // "…" no lugar de "T1 E4" (sem texto no desenho)
}

private fun IconeCruz.claquete(c: Canvas) {
    solido(0xFF2B2F38); rr(c, 14f, 40f, 92f, 54f, 7f)
    solido(0xFFECE8E1); rr(c, 14f, 40f, 92f, 12f, 0f)
    linha(c, 0xFF2B2F38, 6f, 26f, 40f, 34f, 52f, 46f, 40f, 54f, 52f, 66f, 40f, 74f, 52f, 86f, 40f, 94f, 52f)
    c.save(); c.rotate(-16f, 14f, 38f)
    solido(0xFFECE8E1); rr(c, 14f, 24f, 92f, 13f, 2f)
    linha(c, 0xFF2B2F38, 6f, 24f, 24f, 33f, 37f, 44f, 24f, 53f, 37f, 64f, 24f, 73f, 37f, 84f, 24f, 93f, 37f)
    c.restore()
    solido(0xFF8A8F9C); c.drawCircle(15f, 39f, 4f, cheio)
    solido(0xFF6B7080); rr(c, 26f, 62f, 44f, 6f, 3f); rr(c, 26f, 75f, 64f, 6f, 3f)
}

/**
 * Símbolo USB ilustrado (Objeto) para "Rede" (pedido do Paulo, 20/11/2026: o nome "Do computador" e a pasta saíram).
 * Tronco com a seta em cima e a bolinha embaixo; um braço termina em círculo, o outro em quadrado.
 */
private fun IconeCruz.usb(c: Canvas) {
    val corTronco = 0xFF5A9BE0
    linha(c, corTronco, 8f, 60f, 92f, 60f, 28f, 60f, 76f, 30f, 58f, 30f, 58f, 30f, 46f, 60f, 64f, 90f, 48f, 90f, 48f, 90f, 38f)
    vert(0xFF8CC0F5, 0xFF3A6FB8, 8f, 106f)
    p.reset(); p.moveTo(60f, 8f); p.lineTo(73f, 30f); p.lineTo(47f, 30f); p.close(); c.drawPath(p, cheio)
    c.drawCircle(30f, 38f, 9f, cheio)
    rr(c, 81f, 21f, 18f, 18f, 3f)
    c.drawCircle(60f, 96f, 11f, cheio)
    solido(0xFFFFFFFF, .25f); c.drawCircle(57f, 93f, 4f, cheio)
}

private fun IconeCruz.peca(c: Canvas) {
    vert(0xFFFFBE6B, 0xFFD9701B, 20f, 94f)
    p.reset(); p.moveTo(22f, 30f); p.lineTo(44f, 30f); p.arcTo(RectF(44f, 20f, 64f, 40f), 180f, 180f); p.lineTo(88f, 30f); p.lineTo(88f, 54f)
    p.arcTo(RectF(78f, 54f, 98f, 74f), 270f, -180f); p.lineTo(88f, 94f); p.lineTo(22f, 94f); p.close(); c.drawPath(p, cheio)
    solido(0xFFFFFFFF, .2f); rr(c, 26f, 34f, 16f, 10f, 0f)
}

private fun IconeCruz.radio(c: Canvas) {
    linha(c, 0xFF8A8F9C, 3f, 40f, 30f, 88f, 10f)
    solido(0xFF8A8F9C); c.drawCircle(88f, 10f, 3.5f, cheio)
    vert(0xFFD0773F, 0xFF7D3A1C, 28f, 92f); rr(c, 10f, 28f, 100f, 64f, 13f)
    solido(0xFFFFFFFF, .12f); rr(c, 10f, 28f, 100f, 14f, 7f)
    solido(0xFF3A2418); c.drawCircle(38f, 62f, 21f, cheio)
    traco.shader = null; traco.color = cor(0xFF6A4430); traco.strokeWidth = 2f
    traco.pathEffect = android.graphics.DashPathEffect(floatArrayOf(3f, 3f), 0f); c.drawCircle(38f, 62f, 14f, traco); traco.pathEffect = null
    solido(0xFF6A4430); c.drawCircle(38f, 62f, 6f, cheio)
    solido(0xFFF3E1C4); rr(c, 68f, 44f, 32f, 17f, 3f)
    solido(LARANJA); rr(c, 81f, 46f, 2.5f, 13f, 0f)
    solido(0xFF3A2418); c.drawCircle(76f, 76f, 6.5f, cheio); c.drawCircle(93f, 76f, 6.5f, cheio)
}

private fun IconeCruz.microfone(c: Canvas) {
    vert(0xFFE3E6EC, 0xFF8A909C, 8f, 60f); rr(c, 44f, 8f, 32f, 52f, 16f)
    linha(c, 0xFF6B7080, 2f, 48f, 22f, 72f, 22f, 48f, 30f, 72f, 30f, 48f, 38f, 72f, 38f, 48f, 46f, 72f, 46f)
    traco.shader = null; traco.color = cor(0xFF5A606C); traco.strokeWidth = 6f
    r.set(32f, 14f, 88f, 70f); c.drawArc(r, 0f, 180f, false, traco)
    traco.strokeWidth = 7f; c.drawLine(60f, 70f, 60f, 84f, traco); c.drawLine(42f, 90f, 78f, 90f, traco)
    solido(LARANJA); c.drawCircle(92f, 18f, 6f, cheio)
}

private fun IconeCruz.sofa(c: Canvas) {
    solido(0xFF7A5A45); rr(c, 22f, 30f, 76f, 36f, 11f)
    solido(0xFFFFFFFF, .1f); rr(c, 26f, 34f, 68f, 8f, 4f)
    solido(0xFF8F6C53); rr(c, 8f, 48f, 24f, 38f, 11f); rr(c, 88f, 48f, 24f, 38f, 11f)
    solido(0xFFA68066); rr(c, 27f, 60f, 66f, 22f, 7f)
    linha(c, 0xFF7A5A45, 2f, 60f, 62f, 60f, 80f)
    linha(c, 0xFF3A2A20, 5f, 20f, 86f, 20f, 94f, 100f, 86f, 100f, 94f)
}

/** "Dormir em 30 min" (onda 3): lua crescente creme com duas estrelinhas. */
private fun IconeCruz.lua(c: Canvas) {
    val fora = Path().apply { addCircle(52f, 52f, 42f, Path.Direction.CW) }
    val dentro = Path().apply { addCircle(74f, 36f, 34f, Path.Direction.CW) }
    fora.op(dentro, Path.Op.DIFFERENCE)
    vert(0xFFFFEBC4, 0xFFE8A55E, 10f, 94f); c.drawPath(fora, cheio)
    solido(0xFFFFFFFF, .22f); c.drawCircle(26f, 50f, 6f, cheio)
    solido(0xFFFFD166); estrela(c, 96f, 74f, 10f); estrela(c, 108f, 44f, 6.5f)
}

private fun IconeCruz.estrela(c: Canvas, x: Float, y: Float, raio: Float) {
    p.reset()
    for (i in 0 until 8) {
        val a = i * Math.PI / 4 - Math.PI / 2
        val rr = if (i % 2 == 0) raio else raio * 0.38f
        val px = x + (rr * Math.cos(a)).toFloat(); val py = y + (rr * Math.sin(a)).toFloat()
        if (i == 0) p.moveTo(px, py) else p.lineTo(px, py)
    }
    p.close(); c.drawPath(p, cheio)
}

private fun IconeCruz.quadradinhos(c: Canvas) {
    solido(0xFFFF8A55); rr(c, 20f, 10f, 38f, 38f, 10f)
    solido(0xFF7DD3C0); rr(c, 62f, 10f, 38f, 38f, 10f)
    solido(0xFF9AA3FF); rr(c, 20f, 52f, 38f, 38f, 10f)
    solido(0xFFFFD166); rr(c, 62f, 52f, 38f, 38f, 10f)
    if (tipo == Tipo.TODOS_APPS) { solido(0xFF1A1D24, .55f); for (i in 0..2) c.drawCircle(64f + i * 13f, 71f, 3.2f, cheio) }
}
