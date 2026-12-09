package br.paulo.tvlauncher.home

import android.graphics.Canvas
import android.graphics.RectF
import br.paulo.tvlauncher.home.IconeCruz.Companion.ESCALA_TV
import br.paulo.tvlauncher.home.IconeCruz.Companion.TRACO_FINO
import br.paulo.tvlauncher.home.IconeCruz.Companion.easeInOut
import br.paulo.tvlauncher.home.IconeCruz.Companion.easeOut
import br.paulo.tvlauncher.home.IconeCruz.Companion.sino
import br.paulo.tvlauncher.home.IconeCruz.Companion.voltaComMola
import br.paulo.tvlauncher.home.IconeCruz.Tipo

// Estilo Linha do [IconeCruz] (fase 5 da refatoração G): o desenho parado e a animação de cada ícone. O que é do
// Drawable (estado, fase, pincéis) continua no IconesCruz.kt.

// ------------------------------------------------------------------ linha (24 x 24, traço fino de uma cor)

internal fun IconeCruz.linhaFina(c: Canvas) {
    traco.shader = null; traco.color = corTraco; traco.strokeWidth = TRACO_FINO * escalaTraco; traco.pathEffect = null; traco.alpha = 255
    cheio.shader = null; cheio.color = corTraco; cheio.alpha = 255
    fun ret(x0: Float, y0: Float, x1: Float, y1: Float, raio: Float) { r.set(x0, y0, x1, y1); c.drawRoundRect(r, raio, raio, traco) }
    fun tri(x: Float, y: Float, alt: Float) {   // "play" vazado
        p.reset(); p.moveTo(x, y); p.lineTo(x, y + alt); p.lineTo(x + alt * 0.86f, y + alt / 2); p.close(); c.drawPath(p, traco)
    }
    when (tipo) {
        Tipo.CONTINUAR -> {   // seta que dá a volta (retomar) com o play no meio
            r.set(3.5f, 3.5f, 20.5f, 20.5f); c.drawArc(r, -60f, 300f, false, traco)
            c.drawLine(16.25f, 4.64f, 16.6f, 8.6f, traco); c.drawLine(16.25f, 4.64f, 20.1f, 3.9f, traco)
            tri(10.3f, 8.8f, 6.4f)
        }
        Tipo.ASSISTIR, Tipo.TV -> {   // a silhueta EXATA da TV-sofá da logo, só o contorno de fora (18/11/2026, Paulo)
            // Medidas do SVG da marca (quadro 120 x 112) x 0,2, descidas 0,8 para centrar no quadro de 24.
            // Menor que o quadro ([ESCALA_TV]): embaixo do ícone da TV vem a barra do programa, que não pode encostar.
            c.save(); c.scale(ESCALA_TV, ESCALA_TV, 12f, 9f)
            // Antenas saindo do alto da tela (no SVG o pino fica por baixo da moldura cheia; aqui só há contorno).
            if (fase < 0f) { c.drawLine(12f, 6.5f, 7f, 2.9f, traco); c.drawLine(12f, 6.5f, 17.8f, 4.1f, traco) }   // tocando: as da linhaViva
            p.reset()
            p.moveTo(3.4f, 12.6f); p.lineTo(3.4f, 11f); p.quadTo(3.4f, 6.5f, 7.9f, 6.5f); p.lineTo(16.1f, 6.5f)   // tela
            p.quadTo(20.6f, 6.5f, 20.6f, 11f); p.lineTo(20.6f, 12.6f)
            p.lineTo(21.4f, 12.6f); p.quadTo(23.3f, 12.6f, 23.3f, 14.5f); p.lineTo(23.3f, 18.8f)                // braço direito
            p.quadTo(23.3f, 20.7f, 21.8f, 20.7f)
            p.lineTo(22.14f, 22.5f); p.quadTo(22.2f, 23f, 21.72f, 23f); p.lineTo(21.28f, 23f); p.quadTo(20.8f, 23f, 20.6f, 22.56f)   // pé direito
            p.lineTo(19.77f, 20.7f); p.lineTo(4.23f, 20.7f)                                                       // base
            p.lineTo(3.4f, 22.56f); p.quadTo(3.2f, 23f, 2.72f, 23f); p.lineTo(2.28f, 23f); p.quadTo(1.8f, 23f, 1.86f, 22.5f)   // pé esquerdo
            p.lineTo(2.2f, 20.7f); p.quadTo(0.7f, 20.7f, 0.7f, 18.8f); p.lineTo(0.7f, 14.5f); p.quadTo(0.7f, 12.6f, 2.6f, 12.6f)   // braço esquerdo
            p.close()
            c.drawPath(p, traco)
            // O brilhinho do vidro no canto da tela, como na logo (parado; tocando, o da linhaViva atravessa a tela).
            if (fase < 0f) { p.reset(); p.moveTo(7.4f, 13.8f); p.quadTo(7.4f, 11.6f, 9.6f, 11.4f); c.drawPath(p, traco) }
            c.restore()
        }
        Tipo.SERIES -> {   // quadros empilhados (episódios)
            ret(2.5f, 8f, 17.5f, 19.5f, 1.6f)
            p.reset(); p.moveTo(5.5f, 5f); p.lineTo(19f, 5f); p.quadTo(20.5f, 5f, 20.5f, 6.5f); p.lineTo(20.5f, 16.5f); c.drawPath(p, traco)
            tri(8.6f, 11.2f, 5f)
        }
        Tipo.FILMES -> {   // rolo de filme: o quadro com as perfurações dos lados
            ret(3f, 3.5f, 21f, 20.5f, 1.6f)
            c.drawLine(7.5f, 3.5f, 7.5f, 20.5f, traco); c.drawLine(16.5f, 3.5f, 16.5f, 20.5f, traco)
            if (fase < 0f) for (y in floatArrayOf(8f, 12f, 16f)) { c.drawLine(3f, y, 7.5f, y, traco); c.drawLine(16.5f, y, 21f, y, traco) }
        }
        Tipo.REDE -> {   // símbolo USB ("Rede", pedido do Paulo 20/11/2026): tronco, seta, braços com círculo e quadrado
            c.drawLine(12f, 18f, 12f, 5.5f, traco)
            p.reset(); p.moveTo(12f, 2.2f); p.lineTo(14.3f, 5.8f); p.lineTo(9.7f, 5.8f); p.close(); c.drawPath(p, cheio)
            p.reset(); p.moveTo(12f, 15f); p.lineTo(6.5f, 11.8f); p.lineTo(6.5f, 9.4f); c.drawPath(p, traco)
            c.drawCircle(6.5f, 7.8f, 1.6f, cheio)
            p.reset(); p.moveTo(12f, 12.6f); p.lineTo(17.5f, 9.6f); p.lineTo(17.5f, 7.9f); c.drawPath(p, traco)
            r.set(16.1f, 5f, 18.9f, 7.8f); c.drawRect(r, cheio)
            c.drawCircle(12f, 19.8f, 2.1f, cheio)
        }
        Tipo.ADDONS, Tipo.PLUGIN -> {   // peça de encaixe
            p.reset(); p.moveTo(4f, 7f); p.lineTo(9f, 7f); p.arcTo(RectF(9f, 4.5f, 14f, 9.5f), 180f, 180f); p.lineTo(18f, 7f); p.lineTo(18f, 11f)
            p.arcTo(RectF(15.5f, 11f, 20.5f, 16f), 270f, -180f); p.lineTo(18f, 20f); p.lineTo(4f, 20f); p.close(); c.drawPath(p, traco)
        }
        Tipo.OUVIR -> {   // fone: arco e as duas conchas
            r.set(4f, 4f, 20f, 20f); c.drawArc(r, 180f, 180f, false, traco)
            ret(3f, 13f, 7.5f, 20f, 1.6f); ret(16.5f, 13f, 21f, 20f, 1.6f)
        }
        Tipo.RADIO -> {   // rádio: caixa, alça, alto-falante e dial
            ret(3f, 8f, 21f, 20f, 1.8f)
            c.drawLine(7f, 8f, 16.5f, 3.5f, traco)
            c.drawCircle(8.8f, 14f, 2.8f, traco); c.drawLine(14f, 12f, 18f, 12f, traco); c.drawLine(14f, 16f, 18f, 16f, traco)
        }
        Tipo.PODCASTS -> {   // microfone de estúdio
            ret(9f, 3f, 15f, 14f, 3f)
            r.set(5.5f, 6.5f, 18.5f, 17.5f); c.drawArc(r, 0f, 180f, false, traco)
            c.drawLine(12f, 17.5f, 12f, 20.5f, traco); c.drawLine(9f, 20.5f, 15f, 20.5f, traco)
        }
        Tipo.JOGAR, Tipo.JOGOS -> {   // controle
            p.reset()
            p.moveTo(7f, 7f); p.lineTo(17f, 7f)
            p.quadTo(20.5f, 7f, 21.3f, 11f); p.lineTo(22f, 15.5f)
            p.quadTo(22.4f, 18.5f, 20f, 18.5f); p.quadTo(18.4f, 18.5f, 17f, 16.5f); p.lineTo(16f, 15f); p.lineTo(8f, 15f)
            p.lineTo(7f, 16.5f); p.quadTo(5.6f, 18.5f, 4f, 18.5f); p.quadTo(1.6f, 18.5f, 2f, 15.5f)
            p.lineTo(2.7f, 11f); p.quadTo(3.5f, 7f, 7f, 7f); p.close()
            c.drawPath(p, traco)
            c.drawLine(5.6f, 11f, 9.4f, 11f, traco); c.drawLine(7.5f, 9.1f, 7.5f, 12.9f, traco)
            c.drawCircle(15.6f, 11.8f, 0.9f, cheio); c.drawCircle(18f, 10f, 0.9f, cheio)
        }
        Tipo.CENTRAL -> {   // mostrador (o painel de informações da Central de jogos)
            r.set(3f, 5f, 21f, 23f); c.drawArc(r, 150f, 240f, false, traco)
            if (fase < 0f) c.drawLine(12f, 14f, 16f, 9.5f, traco)   // tocando, o ponteiro é o da linhaViva
            c.drawCircle(12f, 14f, 1.3f, cheio)
            c.drawLine(5.5f, 19.5f, 18.5f, 19.5f, traco)
        }
        Tipo.SOFA -> {
            ret(5f, 7f, 19f, 13.5f, 1.8f); ret(2.5f, 11f, 6.5f, 18f, 1.6f); ret(17.5f, 11f, 21.5f, 18f, 1.6f)
            c.drawLine(6.5f, 15f, 17.5f, 15f, traco); c.drawLine(4.5f, 18f, 4.5f, 20.5f, traco); c.drawLine(19.5f, 18f, 19.5f, 20.5f, traco)
        }
        Tipo.APLICATIVOS -> for (x in floatArrayOf(4f, 13.5f)) for (y in floatArrayOf(4f, 13.5f)) ret(x, y, x + 6.5f, y + 6.5f, 1.6f)
        Tipo.TODOS_APPS -> for (x in floatArrayOf(4f, 10.5f, 17f)) for (y in floatArrayOf(4f, 10.5f, 17f)) ret(x, y, x + 3f, y + 3f, 0.8f)
        Tipo.DORMIR -> {   // lua crescente e uma estrela pequena
            p.reset(); p.moveTo(14.5f, 3.6f)
            p.cubicTo(8f, 4.5f, 3.6f, 9.6f, 4.2f, 14.6f); p.cubicTo(4.9f, 19.6f, 10.6f, 22.4f, 16.6f, 19.6f)
            p.cubicTo(11.4f, 18.6f, 8.6f, 14.4f, 9.6f, 10f); p.cubicTo(10.2f, 7.2f, 12f, 5f, 14.5f, 3.6f); p.close()
            c.drawPath(p, traco)
            c.drawLine(18.5f, 5f, 18.5f, 9f, traco); c.drawLine(16.5f, 7f, 20.5f, 7f, traco)
        }
        Tipo.FERRAMENTAS, Tipo.DESPERTADOR, Tipo.CASA, Tipo.CLIMA, Tipo.AJUSTE, Tipo.CONFIG, Tipo.PAINEL, Tipo.AJUDA, Tipo.NAVEGADOR -> ferramenta(c, TRACO_FINO * escalaTraco)
    }
}

// ------------------------------------------------------------------ linha viva (a animação de cada ícone)

/**
 * Desenha, por cima do estático, o que se mexe em [f] (0..1). Cada ícone conta algo dele mesmo: a TV liga (uma
 * linha de varredura desce pela tela), o filme corre na película, o rádio solta ondas pela antena, o fone toca um
 * equalizador, o controle aperta os botões, o ponteiro da Central dá a volta e assenta... Em f = 0 e f = 1 nada
 * aparece além do estático (a passada começa e termina sem salto).
 */
internal fun IconeCruz.linhaViva(c: Canvas, f: Float) {
    val sino = sino(f)   // 0 -> 1 -> 0
    fun alfa(a: Float) { traco.alpha = (a.coerceIn(0f, 1f) * 255).toInt(); cheio.alpha = traco.alpha }
    when (tipo) {
        Tipo.CONTINUAR -> {   // a seta corre a volta inteira e o play dá um passo à frente
            val corre = (f / 0.7f).coerceIn(0f, 1f)
            if (corre in 0.001f..0.999f) {
                val ang = Math.toRadians((-60.0 + 300.0 * corre))
                alfa(sino(corre)); c.drawCircle(12f + 8.5f * Math.cos(ang).toFloat(), 12f + 8.5f * Math.sin(ang).toFloat(), 1.1f, cheio)
            }
            val passo = sino(((f - 0.6f) / 0.4f).coerceIn(0f, 1f))
            if (passo > 0f) { alfa(passo); c.drawLine(17.6f, 10f, 18.6f, 12f, traco); c.drawLine(18.6f, 12f, 17.6f, 14f, traco) }
        }
        Tipo.ASSISTIR, Tipo.TV -> {   // a TV-sofá mexe as antenas, como quem procura o sinal
            // As antenas balançam (o miolo continua vazio: nada desenhado dentro do contorno).
            c.save(); c.scale(ESCALA_TV, ESCALA_TV, 12f, 9f)
            // As antenas balançam procurando o sinal...
            // 25/11/2026 (Paulo: "sutil demais" no card da barra): o balanço era de 12 graus, agora vai e volta
            // dos dois lados (procurando o sinal de verdade) com 24 graus.
            val balanco = kotlin.math.sin(f * 2f * Math.PI.toFloat()) * 24f * sino
            alfa(1f); c.save(); c.rotate(balanco, 12f, 6.5f)
            c.drawLine(12f, 6.5f, 7f, 2.9f, traco); c.drawLine(12f, 6.5f, 17.8f, 4.1f, traco); c.restore()
            // ...e o brilhinho do vidro atravessa a tela da esquerda para a direita e volta ao canto.
            val dx = 7.6f * sino
            p.reset(); p.moveTo(7.4f + dx, 13.8f); p.quadTo(7.4f + dx, 11.6f, 9.6f + dx, 11.4f); c.drawPath(p, traco)
            c.restore()
        }
        Tipo.SERIES -> {   // o próximo episódio: o quadro de trás sobe e volta
            alfa(sino); val d = 1.4f * sino
            p.reset(); p.moveTo(5.5f + d, 5f - d); p.lineTo(19f + d, 5f - d); p.quadTo(20.5f + d, 5f - d, 20.5f + d, 6.5f - d); p.lineTo(20.5f + d, 16.5f - d)
            c.drawPath(p, traco)
        }
        Tipo.FILMES -> {   // a película corre: as perfurações descem um quadro
            c.save(); r.set(3.6f, 4.1f, 20.4f, 19.9f); c.clipRect(r)
            val off = 4f * easeInOut(f)   // as perfurações estáticas (8, 12, 16) descem um quadro e voltam ao lugar
            for (y in floatArrayOf(4f, 8f, 12f, 16f)) {
                val yy = y + off
                alfa(1f); c.drawLine(3.6f, yy, 7.5f, yy, traco); c.drawLine(16.5f, yy, 20.4f, yy, traco)
            }
            c.restore()
        }
        Tipo.REDE -> {   // dois sinais sobem pelo tronco até a seta (dado passando) e a seta pisca ao receber
            // 25/11/2026 (Paulo: "sutil demais"): o ponto era um só e pequeno (1,3).
            for (k in 0..1) {
                val g = ((f - k * 0.25f) / 0.75f).coerceIn(0f, 1f)
                if (g <= 0f || g >= 1f) continue
                alfa(sino(g)); c.drawCircle(12f, 18f - 12.5f * easeInOut(g), 2f, cheio)
            }
            val chega = sino(((f - 0.55f) / 0.45f).coerceIn(0f, 1f))
            if (chega > 0f) { alfa(chega); c.drawCircle(12f, 4f, 3.2f, traco) }
        }
        Tipo.ADDONS, Tipo.PLUGIN -> {   // uma peça nova chega e encaixa no dente da direita
            val x = 6f * (1f - easeOut((f / 0.6f).coerceIn(0f, 1f)))
            alfa(sino(((f) / 0.9f).coerceIn(0f, 1f)))
            r.set(18.8f + x, 12.3f, 22f + x, 14.7f); c.drawRoundRect(r, 0.8f, 0.8f, traco)
        }
        Tipo.OUVIR -> {   // o som toca: um equalizador pequeno entre as conchas
            for ((i, x) in floatArrayOf(10f, 12f, 14f).withIndex()) {
                val h = sino * (1.5f + 2.6f * kotlin.math.abs(kotlin.math.sin((f * 3f + i * 0.33f) * Math.PI.toFloat())))
                if (h > 0.05f) { alfa(1f); c.drawLine(x, 19.5f, x, 19.5f - h, traco) }
            }
        }
        Tipo.RADIO -> {   // a antena solta ondas
            for (k in 0..1) {
                val g = ((f - k * 0.3f) / 0.7f).coerceIn(0f, 1f)
                if (g <= 0f || g >= 1f) continue
                val raio = 1.5f + 3.5f * g
                alfa(sino(g)); r.set(16.5f - raio, 3.5f - raio, 16.5f + raio, 3.5f + raio); c.drawArc(r, -80f, 90f, false, traco)
            }
        }
        Tipo.PODCASTS -> {   // alguém fala: o nível sobe na cápsula
            val n = (sino * 3.99f).toInt()
            alfa(1f); for (i in 0 until n) { val y = 11.5f - i * 2.3f; c.drawLine(10.8f, y, 13.2f, y, traco) }
        }
        Tipo.JOGAR, Tipo.JOGOS -> {   // os botões são apertados, um e depois o outro
            val a = sino(((f) / 0.5f).coerceIn(0f, 1f)); val b = sino(((f - 0.5f) / 0.5f).coerceIn(0f, 1f))
            if (a > 0f) { alfa(a); c.drawCircle(15.6f, 11.8f, 1.9f, traco) }
            if (b > 0f) { alfa(b); c.drawCircle(18f, 10f, 1.9f, traco) }
        }
        Tipo.CENTRAL -> {   // o ponteiro vai ao começo do mostrador e volta, assentando
            val ang = if (f < 0.3f) -48f - 112f * easeOut(f / 0.3f) else -160f + 112f * voltaComMola((f - 0.3f) / 0.7f)
            val rad = Math.toRadians(ang.toDouble())
            alfa(1f); c.drawLine(12f, 14f, 12f + 6f * Math.cos(rad).toFloat(), 14f + 6f * Math.sin(rad).toFloat(), traco)
        }
        Tipo.SOFA -> {   // alguém senta: a almofada afunda e volta
            alfa(sino); c.drawLine(8f, 13.5f + 0.9f * sino, 16f, 13.5f + 0.9f * sino, traco)
        }
        Tipo.APLICATIVOS -> {   // os quadros se acendem um depois do outro (Z)
            for ((i, xy) in arrayOf(floatArrayOf(4f, 4f), floatArrayOf(13.5f, 4f), floatArrayOf(4f, 13.5f), floatArrayOf(13.5f, 13.5f)).withIndex()) {
                val g = sino(((f - i * 0.15f) / 0.55f).coerceIn(0f, 1f))
                if (g > 0f) { cheio.alpha = (g * 0.55f * 255).toInt(); r.set(xy[0] + 1.6f, xy[1] + 1.6f, xy[0] + 4.9f, xy[1] + 4.9f); c.drawRoundRect(r, 0.8f, 0.8f, cheio) }
            }
        }
        Tipo.TODOS_APPS -> {   // uma onda em diagonal pelos nove
            for ((i, x) in floatArrayOf(4f, 10.5f, 17f).withIndex()) for ((j, y) in floatArrayOf(4f, 10.5f, 17f).withIndex()) {
                val g = sino(((f - (i + j) * 0.12f) / 0.5f).coerceIn(0f, 1f))
                if (g > 0f) { cheio.alpha = (g * 0.7f * 255).toInt(); r.set(x, y, x + 3f, y + 3f); c.drawRoundRect(r, 0.8f, 0.8f, cheio) }
            }
        }
        Tipo.DORMIR -> {   // um "z" pequeno sobe da lua e some
            val y = 15.5f - 5f * f; val x = 14.5f + 1.5f * f; val t = 1.6f
            alfa(sino); c.drawLine(x, y, x + t, y, traco); c.drawLine(x + t, y, x, y + t, traco); c.drawLine(x, y + t, x + t, y + t, traco)
        }
        Tipo.DESPERTADOR -> {   // o martelinho bate nos dois sinos
            alfa(sino); c.drawLine(10.2f, 3.2f, 13.8f, 3.2f, traco)
        }
        Tipo.CLIMA -> {   // os raios do sol brilham
            alfa(sino); c.drawCircle(9f, 9f, 5.4f, traco)
        }
        Tipo.FERRAMENTAS, Tipo.CASA, Tipo.AJUSTE, Tipo.CONFIG, Tipo.PAINEL, Tipo.AJUDA, Tipo.NAVEGADOR -> {   // a luz da janela / o ponto acende de leve
            cheio.alpha = (sino * 0.6f * 255).toInt(); c.drawCircle(12f, 12f, 1.4f, cheio)
        }
    }
    traco.alpha = 255; cheio.alpha = 255
}
