package br.paulo.tvlauncher.home

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.widget.TextView
import br.paulo.tvlauncher.Estilo

/**
 * A cor do mundo no título das telas internas (11/12/2026, análise de vieses #2(b); Paulo escolheu "A · Cor no título").
 * Porquê: na HOME cada mundo tem a sua cor, mas ao entrar em Rádio, Filmes ou Jogos a tela virava grafite neutro e a pista
 * de "onde estou" sumia (sem continuidade, o olho reaprende o lugar a cada tela). Para quê: quem entra no Rádio vê o mesmo
 * turquesa do Ouvir que acabou de escolher na HOME. Como: um azulejo ([IconeCruz.Estilo.AZULEJO], a mesma peça da HOME e
 * das Configurações) ao lado do título e um traço fino embaixo dele, os dois na cor do mundo ([IconeCruz.corLinha], que
 * respeita a "Cor única" escolhida em Cores dos ícones). Tela do mundo neutro (Configurações, Casa...) fica como está.
 * Referências (Mobbin, 11/12): Atoms (ícone da seção ao lado do título) e WhatsApp (ícones da categoria na cor da marca);
 * a cor fica só na marca do título, nunca no fundo: o escuro segue grafite (regra do Paulo).
 */
object WorldMark {
    /** O ícone de cada tela (o da HOME que leva a ela); a que não está aqui usa o ícone do mundo dela. */
    private val ICONES = mapOf(
        "FilmesActivity" to IconeCruz.Tipo.FILMES, "SeriesActivity" to IconeCruz.Tipo.SERIES, "PlayerActivity" to IconeCruz.Tipo.TV,
        "RadioActivity" to IconeCruz.Tipo.RADIO, "PodcastsActivity" to IconeCruz.Tipo.PODCASTS, "PodcastPlayerActivity" to IconeCruz.Tipo.PODCASTS,
        "JogosActivity" to IconeCruz.Tipo.JOGOS, "MidiaRedeActivity" to IconeCruz.Tipo.REDE, "AddonsActivity" to IconeCruz.Tipo.ADDONS,
    )

    /** O ícone da categoria de cada mundo na HOME (é dele que vem a cor). Null = neutro, sem marca. */
    fun categoria(w: World): IconeCruz.Tipo? = when (w) {
        World.WATCH -> IconeCruz.Tipo.ASSISTIR
        World.LISTEN -> IconeCruz.Tipo.OUVIR
        World.PLAY -> IconeCruz.Tipo.JOGAR
        World.NEUTRAL -> null
    }

    fun iconeDaTela(nome: String): IconeCruz.Tipo? = categoria(World.ofScreen(nome))?.let { ICONES[nome] ?: it }

    /** A cor do mundo da tela, ou null no neutro. */
    fun cor(ctx: Context?): Int? = categoria(World.of(ctx))?.let { IconeCruz.corLinha(it) }

    /** Põe o azulejo e o traço no [titulo] da tela [ctx]. Chamar uma vez, ao criar o título; no neutro não faz nada. */
    fun marcar(ctx: Context, titulo: TextView) {
        val cor = cor(ctx) ?: return
        val tipo = iconeDaTela(ctx.javaClass.simpleName) ?: return
        val lado = (titulo.textSize * 1.05f).toInt()
        val icone = IconeCruz(tipo, IconeCruz.Estilo.AZULEJO).apply { corAzulejo = cor; setBounds(0, 0, lado, lado) }
        titulo.setCompoundDrawablesRelative(icone, null, null, null)
        titulo.compoundDrawablePadding = Estilo.dp(ctx, 12)
        titulo.background = Traco(cor, Estilo.dp(ctx, 3).toFloat(), lado + Estilo.dp(ctx, 12) + Estilo.dp(ctx, 28).toFloat())
        titulo.setPaddingRelative(titulo.paddingStart, titulo.paddingTop, titulo.paddingEnd, titulo.paddingBottom + Estilo.dp(ctx, 10))
    }

    /** O traço fino embaixo do título, a partir da borda esquerda (o app não espelha o layout; o título é LEFT). */
    class Traco(cor: Int, private val alto: Float, private val largo: Float) : Drawable() {
        private val tinta = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = cor; style = Paint.Style.FILL }
        private val r = RectF()
        override fun draw(c: Canvas) {
            val b = bounds
            r.set(b.left.toFloat(), b.bottom - alto, b.left + minOf(largo, b.width().toFloat()), b.bottom.toFloat())
            c.drawRoundRect(r, alto / 2f, alto / 2f, tinta)
        }
        override fun setAlpha(alpha: Int) { tinta.alpha = alpha }
        override fun setColorFilter(cf: ColorFilter?) { tinta.colorFilter = cf }
        @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
}
