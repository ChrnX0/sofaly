package br.paulo.tvlauncher.home

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.image.Images

/**
 * A arte de cada app na HOME (refatoração G, HOME passo 2, 02/12/2026): saiu da MainActivity sem mudar nada. A capa
 * (banner de TV reduzido + as cores do ícone, para quando não há banner) e o ícone da cruz no estilo escolhido. Só
 * desenha: quem guarda (os mapas capas e iconeCruzApp) continua sendo a MainActivity, que chama isto na fila dos apps.
 */
object HomeAppArt {
    /** Cores de quando o app não tem nada para tirar cor (grafite neutro + o fundo do tema). */
    private fun coresPadrao() = intArrayOf(0xFF2C2C29.toInt(), Estilo.FUNDO)

    /** A capa de [pacote]: banner reduzido (null = o app não tem) e as cores do ícone. Fora da thread da tela. */
    fun cover(ctx: Context, pacote: String, icone: Drawable?): Pair<Bitmap?, IntArray> {
        val pm = ctx.packageManager
        val b = CapaFoco.banner(pm, pacote)?.let { runCatching { CapaFoco.bitmapReduzido(it) }.getOrNull() }
        val ic = icone ?: runCatching { Images.systemIcon("home/HomeAppArt", pm, pacote) }.getOrNull()
        val cores = ic?.let { runCatching { CapaFoco.corDoIcone(it) }.getOrNull() } ?: coresPadrao()
        return b to cores
    }

    /**
     * O ícone de [item] no estilo [estilo] (roda na fila dos apps). Banner: a arte de TV em 16:9 com cantos arredondados
     * ([capa]), ou o ícone sobre a cor dele quando o app não tem banner. Redondo: o ícone num círculo. Solto: o traço do
     * ícone sem fundo (sem traço legível, o redondo). Tamanho: o do ícone grande da cruz, em pixels da TV.
     * [doPacote] = ícone de pacote de ícones (ou trocado à mão): no banner, vence a arte do app. null se falhar.
     */
    fun crossIcon(ctx: Context, item: HomeAppLoader.Item, estilo: LayoutHome.IconeAppCruz, capa: Pair<Bitmap?, IntArray>?,
                  doPacote: Drawable?): Bitmap? = runCatching {
        val res = ctx.resources
        val d = res.displayMetrics.density
        val l = (CrossMeasures.ICONE_L * d).toInt()
        when (estilo) {
            LayoutHome.IconeAppCruz.BANNER -> {
                val a = l * 9 / 16
                val out = Images.create("home/HomeAppArt", l, a, Bitmap.Config.ARGB_8888)
                val c = Canvas(out)
                val raio = 10f * d
                val forma = Path().apply { addRoundRect(RectF(0f, 0f, l.toFloat(), a.toFloat()), raio, raio, Path.Direction.CW) }
                c.clipPath(forma)
                val banner = capa?.first
                if (doPacote != null) {
                    // Ícone de pacote: numa placa da moldura da cruz.
                    c.drawColor(0xFF1C1C1A.toInt())
                    val brilho = Paint().apply {
                        shader = LinearGradient(0f, 0f, 0f, a.toFloat(), 0x1FFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
                    }
                    c.drawRect(0f, 0f, l.toFloat(), a.toFloat(), brilho)
                    val t = (a * 0.68f).toInt()
                    doPacote.setBounds((l - t) / 2, (a - t) / 2, (l + t) / 2, (a + t) / 2)
                    doPacote.draw(c)
                } else if (banner != null && !banner.isRecycled) {
                    // corte central, como a capa grande (CapaFoco): preenche o 16:9 sem deformar
                    val esc = maxOf(l.toFloat() / banner.width, a.toFloat() / banner.height)
                    val w = banner.width * esc; val h = banner.height * esc
                    c.drawBitmap(banner, null, RectF((l - w) / 2, (a - h) / 2, (l + w) / 2, (a + h) / 2), Paint(Paint.FILTER_BITMAP_FLAG))
                } else {
                    val cores = capa?.second ?: coresPadrao()
                    c.drawColor(cores[0])
                    val t = (a * 0.72f).toInt()
                    val ic = round(ctx, item.icone, t)
                    c.drawBitmap(ic, (l - t) / 2f, (a - t) / 2f, null)
                    ic.recycle()
                }
                out
            }
            LayoutHome.IconeAppCruz.REDONDO -> round(ctx, item.icone, (CrossMeasures.ICONE_A * d).toInt())
            LayoutHome.IconeAppCruz.SOLTO -> {
                val traco = DesenhoHome.iconeTraco(res, item.icone, duotom = false)
                val t = (CrossMeasures.ICONE_A * d).toInt()
                if (traco == null) round(ctx, item.icone, t)
                else Images.create("home/HomeAppArt", t, t, Bitmap.Config.ARGB_8888).also { traco.setBounds(0, 0, t, t); traco.draw(Canvas(it)) }
            }
        }
    }.getOrNull()

    /** O ícone (já do tamanho cheio, DesenhoHome.iconeRedondo) recortado em círculo de [t] px. */
    fun round(ctx: Context, icone: Drawable, t: Int): Bitmap {
        val out = Images.create("home/HomeAppArt", t, t, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.clipPath(Path().apply { addCircle(t / 2f, t / 2f, t / 2f, Path.Direction.CW) })
        icone.constantState?.newDrawable(ctx.resources)?.let { it.setBounds(0, 0, t, t); it.draw(c) }
        return out
    }
}
