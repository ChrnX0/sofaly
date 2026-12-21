package br.paulo.tvlauncher

import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.text.format.DateFormat
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import br.paulo.tvlauncher.home.CrossMeasures
import br.paulo.tvlauncher.listen.CapaOuvir
import br.paulo.tvlauncher.listen.IconeOuvir
import br.paulo.tvlauncher.listen.PodcastFeed
import br.paulo.tvlauncher.listen.PodcastPlayerLogic
import br.paulo.tvlauncher.listen.Podcasts
import br.paulo.tvlauncher.resources.R

/** A fila "A seguir" do player de podcast, saída de PodcastPlayerActivity.kt (Refatoração G, fase 5). */

/** Lê o feed do podcast (disco, fora da tela) e monta a fila "A seguir". */
internal fun PodcastPlayerActivity.carregarFila(e: OuvirServico.EpisodioTocando) {
    val chave = e.feed + "\u0001" + e.ep.guid
    if (filaDe == chave) return
    filaDe = chave
    guardadaMs = 0L
    val app = applicationContext
    Podcasts.naFila {
        val f = Podcasts.feed(app, e.feed)
        val pos = Podcasts.posicoes(app)
        val prot = Podcasts.protegido(app)
        val l = PodcastPlayerLogic.aSeguir(f?.episodios.orEmpty().filter { Podcasts.visivel(it, prot) }, e.ep.guid,
            { x -> pos[Podcasts.chave(e.feed, x.guid)]?.ouvido == true })
        val g = pos[Podcasts.chave(e.feed, e.ep.guid)]?.takeIf { !it.ouvido }?.ms ?: 0L
        runOnUiThread { if (!isDestroyed && filaDe == chave) { guardadaMs = g; mostrarFila(l); atualizarTempo() } }
    }
}

internal fun PodcastPlayerActivity.cartaoSeguir(x: PodcastFeed.Episodio, e: OuvirServico.EpisodioTocando?): View = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
    setPaddingRelative(dpi(6), dpi(6), dpi(10), dpi(6))
    val c = CapaOuvir(this@cartaoSeguir, 12f).apply {
        fonte(fonteForte); cobrir = true; monograma = CapaOuvir.iniciais(e?.podcast.orEmpty())
        cor = IconeOuvir.cor(IconeOuvir.Tipo.PODCAST); carregar(e?.capaPodcast?.ifEmpty { x.capa } ?: x.capa, 160)
    }
    addView(c, LinearLayout.LayoutParams(dpi(PodcastPlayerActivity.SEGUIR_CAPA), dpi(PodcastPlayerActivity.SEGUIR_CAPA)))
    val t = texto(18f, Estilo.TEXTO, forte = true, linhas = 2)
    val d = texto(18f, CrossMeasures.COR_SUB)
    addView(LinearLayout(this@cartaoSeguir).apply {
        orientation = LinearLayout.VERTICAL
        addView(t, LinearLayout.LayoutParams(-1, -2))
        addView(d, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dpi(4) })
    }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dpi(12) })
    val larguraTexto = dpi(PodcastPlayerActivity.SEGUIR_L - PodcastPlayerActivity.SEGUIR_CAPA - 6 - 10 - 12)
    t.text = caber(x.titulo, t, larguraTexto, 2)
    d.text = caber(listOfNotNull(
        x.dataMs.takeIf { it > 0 }?.let { dataCurta(it) },
        x.duracaoS.takeIf { it > 0 }?.let { getString(R.string.pod_minutos, maxOf(1, (it + 59) / 60)) },
    ).joinToString(" · "), d, larguraTexto, 1)
    background = GradientDrawable().apply { cornerRadius = dp(br.paulo.tvlauncher.Estilo.RAIO.toFloat()); setColor(0x00000000) }
}

/** "13 de nov." / "Nov 13": dia e mês na ordem da língua, sem o ano. */
internal fun PodcastPlayerActivity.dataCurta(ms: Long): String =
    DateFormat.format(DateFormat.getBestDateTimePattern(java.util.Locale.getDefault(), "dMMM"), ms).toString()

/** Corta para caber sem as reticências do layout (a mesma regra da cruz). */
internal fun PodcastPlayerActivity.caber(texto: String, tv: TextView, largura: Int, linhas: Int): String {
    if (texto.isEmpty() || largura <= 0) return texto
    val l = android.text.StaticLayout.Builder.obtain(texto, 0, texto.length, tv.paint, largura).setIncludePad(false).build()
    if (l.lineCount <= linhas) return texto
    val inicio = l.getLineStart(linhas - 1)
    return texto.substring(0, inicio) + TextUtils.ellipsize(texto.substring(inicio), tv.paint, largura.toFloat(), TextUtils.TruncateAt.END)
}
