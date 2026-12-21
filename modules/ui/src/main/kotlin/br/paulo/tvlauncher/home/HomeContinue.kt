package br.paulo.tvlauncher.home

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import br.paulo.tvlauncher.family.Perfil
import br.paulo.tvlauncher.image.Images
import br.paulo.tvlauncher.listen.Podcasts
import br.paulo.tvlauncher.listen.Radios

/**
 * O que o Continuar da cruz mostra além de TV, série e filme (refatoração G, HOME passo 5, 02/12/2026: saiu da
 * MainActivity sem mudar o que aparece): os cards de conteúdo dos apps, a última rádio, o podcast parado no meio, os
 * apps de mídia tocados por último (com a capa já arredondada) e quantos podcasts você segue. Só lê: roda na fila dos
 * apps da HOME, e a MainActivity guarda o resultado e desenha.
 */
object HomeContinue {
    /** Uma entrada de app de mídia no Continuar, com a capa já pronta (lida fora da tela). */
    class Media(val registro: MidiaRecente.Registro, val capa: Drawable?)

    /** [mediaByApp] = o último título de cada app de mídia (a linha de baixo do app na cruz). */
    class Loaded(val appCards: List<AppChannels.Card>, val radio: Pair<Radios.Radio, Long>?,
                 val mediaByApp: Map<String, MidiaRecente.Registro>, val followedPodcasts: Int, val podcast: Podcasts.Posicao?,
                 val media: List<Media>)

    /**
     * Lê tudo de uma vez, fora da thread da tela. [maxMedia] = quantos apps de mídia entram no Continuar.
     * [readCards] = false pula os cartões dos apps ([AppChannels.ler], consulta ao provedor de TV do sistema, que no boot
     * ainda está frio): [Loaded.appCards] volta vazio e quem chama mantém os que já tinha (14/12/2026, depuração do boot).
     */
    fun load(ctx: Context, maxMedia: Int, readCards: Boolean = true): Loaded {
        // Os canais dos apps também alimentam o painel de "Todos os apps" na forma Pastas e canais (B, 22/11/2026).
        // Barra única (24/11/2026, Paulo: "sim" aos cards com o conteúdo dos apps, como no Projectivy): lê sempre.
        val cards = if (readCards) AppChannels.ler(ctx) else emptyList()
        val radio = runCatching { Radios.ultima(ctx) }.getOrNull()
        val perfilDados = runCatching { Perfil.chaveDados(ctx) }.getOrDefault("")
        val recentes = runCatching { MidiaRecente.validos(MidiaRecente.ler(ctx), System.currentTimeMillis(), perfilDados) }.getOrNull()
        val assinaturas = runCatching { Podcasts.assinaturas(ctx) }.getOrNull()
        val podcast = runCatching {
            Podcasts.continuar(Podcasts.posicoes(ctx), assinaturas!!.map { it.url }.toSet(), max = 1).firstOrNull()
        }.getOrNull()
        val pm = ctx.packageManager
        val media = runCatching {
            recentes!!.filter { r -> pm.getLeanbackLaunchIntentForPackage(r.pacote) != null || pm.getLaunchIntentForPackage(r.pacote) != null }
                .take(maxMedia)
                .map { r -> Media(r, MidiaRecente.capa(ctx, r.pacote, r.perfil)?.let { roundedCover(ctx, it) }) }
        }.getOrDefault(emptyList())
        return Loaded(cards, radio, recentes?.associateBy { it.pacote } ?: emptyMap(), assinaturas?.size ?: 0, podcast, media)
    }

    /** A capa da música/episódio com cantos arredondados (como os ícones), num bitmap nosso; [b] é reciclado. */
    private fun roundedCover(ctx: Context, b: Bitmap): Drawable {
        val out = Images.create("home/HomeContinue", b.width, b.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val raio = minOf(b.width, b.height) * 0.12f
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        c.drawRoundRect(RectF(0f, 0f, b.width.toFloat(), b.height.toFloat()), raio, raio, p)
        b.recycle()
        return BitmapDrawable(ctx.resources, out)
    }
}
