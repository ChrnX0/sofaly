package br.paulo.tvlauncher.home

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.MainActivity
import br.paulo.tvlauncher.PodcastsActivity
import br.paulo.tvlauncher.RadioActivity
import br.paulo.tvlauncher.abrirPrevisao
import br.paulo.tvlauncher.listen.BarrasSom
import br.paulo.tvlauncher.listen.OuvirEstado
import br.paulo.tvlauncher.listen.TocandoAgoraTv
import br.paulo.tvlauncher.mostrarTocando
import br.paulo.tvlauncher.pilula
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.weather.IconeEclipse

private const val MATCH = android.view.ViewGroup.LayoutParams.MATCH_PARENT

/**
 * Duas pílulas da barra de cima da HOME, montadas pela montarTela (HomeScreenBuild.kt): a do clima ([ícone] 24° ·
 * chuva 20%, OK abre a previsão) e a do "Tocando agora" (capa, barrinhas, título e app; OK pausa ou continua, segurar
 * abre). As cápsulas de vidro onde elas entram continuam na montarTela. Saíram de HomeScreenBuild.kt em 08/12/2026 sem
 * mudar nada.
 */
internal fun MainActivity.montarPilulaClima(): LinearLayout {
    // Pílula do clima: [ícone] 24° · chuva 20% (ou a condição de agora). O ícone pode ser imagem, texto ou o eclipse.
    climaViews.txtIcone = texto(16f, Color.WHITE).apply { gravity = Gravity.CENTER; includeFontPadding = false }
    climaViews.imgIcone = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER; visibility = View.GONE }
    climaViews.iconeEclipse = IconeEclipse(this).apply { visibility = View.GONE }
    val caixaIcone = FrameLayout(this).apply {
        addView(climaViews.txtIcone, FrameLayout.LayoutParams(MATCH, MATCH, Gravity.CENTER))
        addView(climaViews.imgIcone, FrameLayout.LayoutParams(MATCH, MATCH))
        addView(climaViews.iconeEclipse, FrameLayout.LayoutParams(MATCH, MATCH))
    }
    climaViews.txtTemp = texto(15f, Color.WHITE, fonteUi).apply { includeFontPadding = false; text = "…" }
    // Máxima e mínima não aparecem mais na HOME (estão na tela do clima); os campos ficam para o código que os preenche.
    climaViews.txtMax = texto(Estilo.Leitura.DICA, textoClaro).apply { visibility = View.GONE }
    climaViews.txtMin = texto(Estilo.Leitura.DICA, textoClaro).apply { visibility = View.GONE }
    climaViews.txtChuva = texto(Estilo.Leitura.DICA, textoClaro).apply {
        includeFontPadding = false
        // Uma linha de verdade: só com maxLines o Android quebrava na palavra e cortava sem "…" ("Chuva" sozinho na
        // asa da barra única, Sala 30/11/2026). Com o foco no clima o texto rola (marquee) e se lê inteiro.
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.END
        marqueeRepeatLimit = -1
        maxWidth = dp(320)   // 200 cortava "Poucas nuvens - Chuva 51% em 3 h" (Sala, 07/11); encolhe se faltar espaço (abaixo)
    }
    climaViews.linhaChuva = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(texto(Estilo.Leitura.DICA, textoClaro).apply { text = " · "; includeFontPadding = false })
        addView(climaViews.txtChuva)
        climaViews.iconeChance = ImageView(this@montarPilulaClima).apply {
            setImageDrawable(IconeLinha(IconeLinha.Tipo.CHUVA, corDada = IconeLinha.corDoTema(IconeLinha.Tipo.CHUVA, textoClaro)))
            visibility = View.GONE
        }
        addView(climaViews.iconeChance, LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(4) })
        climaViews.txtChance = texto(Estilo.Leitura.DICA, textoClaro).apply { includeFontPadding = false; visibility = View.GONE }
        addView(climaViews.txtChance)
        // Sem texto de chuva, o " · " ficava solto ("… ·" na pílula do clima; crítica de design 19/11/2026).
        visibility = View.GONE
    }
    climaViews.txtChuva.addTextChangedListener(espelho { if (!climaEstado.chuvaSoCurta) climaViews.linhaChuva.visibility = if (climaViews.txtChuva.text.isNullOrBlank()) View.GONE else View.VISIBLE })
    return pilula(vidro = false).apply {
        addView(caixaIcone, LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(6) })
        addView(climaViews.txtTemp)
        addView(climaViews.linhaChuva)
        setOnClickListener { abrirPrevisao() }
        ouvintesJanela.focus { _, _ ->
            val foco = hasFocus()
            if (climaViews.txtChuva.isSelected != foco) {
                climaViews.txtChuva.ellipsize = if (foco) TextUtils.TruncateAt.MARQUEE else TextUtils.TruncateAt.END
                climaViews.txtChuva.isSelected = foco
            }
        }
    }
}

internal fun MainActivity.montarPilulaTocando() {
    // Ideia 75 (14/11/2026): "Tocando agora", cápsula própria depois do clima (chave Tocando agora, em Extras). Capa do
    // que toca (ou o ícone do app), barrinhas que mexem só tocando, título e artista/app. OK pausa ou continua; segurar
    // OK abre o app. Some sem nada tocando e 10 min depois de pausar (ver mostrarTocando).
    tocando.capa = ImageView(this).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(v: View, o: android.graphics.Outline) = o.setRoundRect(0, 0, v.width, v.height, dp(5).toFloat())
        }
        clipToOutline = true
    }
    tocando.barras = BarrasSom(this)
    val corSub = 0xB3FFF3E6.toInt()
    tocando.titulo = texto(Estilo.Leitura.DICA, Estilo.TEXTO, Typeface.create(fonteUi, Typeface.BOLD)).apply {
        includeFontPadding = false; maxLines = 1; ellipsize = TextUtils.TruncateAt.END; maxWidth = dp(220)
    }
    tocando.sub = texto(Estilo.Leitura.DICA, corSub).apply {
        includeFontPadding = false; maxLines = 1; ellipsize = TextUtils.TruncateAt.END; maxWidth = dp(130)
    }
    tocando.pilula = pilula(vidro = false).apply {
        setPaddingRelative(dp(6), 0, dp(14), 0)   // a capa encosta mais na borda que um ícone
        addView(tocando.capa, LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(8) })
        addView(tocando.barras, LinearLayout.LayoutParams(dp(11), dp(12)).apply { marginEnd = dp(8) })
        addView(tocando.titulo)
        addView(texto(Estilo.Leitura.DICA, corSub).apply { text = " · "; includeFontPadding = false })
        addView(tocando.sub)
        setOnClickListener {
            tocando.barras.tocando = !tocando.barras.tocando   // resposta na hora; o aviso da sessão confirma
            filaApps.execute { runCatching { TocandoAgoraTv.controlar(this@montarPilulaTocando, "alternar") } }
        }
        setOnLongClickListener {
            // A nossa rádio (Ouvir, 17/11/2026): abrir a tela dela ou parar. Outro app: abre o app, como antes.
            if (tocando.nosso) Estilo.lista(this@montarPilulaTocando, tocando.titulo.text, listOf(getString(if (tocando.tipoNosso == "podcast") R.string.pod_abrir_tela else R.string.ouv_abrir), getString(R.string.ra_parar))) { i ->
                if (i == 0) runCatching { startActivity(Intent(this@montarPilulaTocando, if (tocando.tipoNosso == "podcast") PodcastsActivity::class.java else RadioActivity::class.java)) }
                else { OuvirEstado.comandar(this@montarPilulaTocando, OuvirEstado.PARAR); mostrarTocando(null, null) }
            } else tocando.pacote?.let { abrir(it) }
            true
        }
    }
}
