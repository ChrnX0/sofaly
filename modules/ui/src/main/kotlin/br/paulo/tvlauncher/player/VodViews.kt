package br.paulo.tvlauncher.player

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.SurfaceView
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.VodActivity
import br.paulo.tvlauncher.VodActivity.Companion.EXTRA_CORTINA_IMAGEM
import br.paulo.tvlauncher.VodActivity.Companion.EXTRA_CORTINA_LINHA
import br.paulo.tvlauncher.VodActivity.Companion.EXTRA_CORTINA_TITULO
import br.paulo.tvlauncher.VodActivity.Companion.EXTRA_TITULO
import br.paulo.tvlauncher.resources.R

/**
 * As vistas do player de filmes e séries (fase 5 da refatoração G, 09/12/2026): o que o onCreate do [VodActivity]
 * desenhava, tal e qual, num arquivo próprio. Vídeo, cortina, barra, Ilha, avisos, as duas legendas, a capa da música,
 * a pílula "Pular abertura", a miniatura do avanço e o quadro técnico, na mesma ordem de camadas.
 */
internal fun VodActivity.montarTela() {
    val raiz = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
    video = SurfaceView(this)
    modoImagem = PlayerImagem.modo(this)
    raiz.addView(video, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
    // Zero tela preta (estudo A, 20/11/2026): até o primeiro quadro, a cena do episódio (ou só o título) em vez do
    // preto com "Carregando". Fica por baixo da barra e dos avisos; some com um esmaecer curto quando o vídeo aparece.
    cortina = CortinaVideo.montar(this, intent.getStringExtra(EXTRA_CORTINA_IMAGEM), intent.getStringExtra(EXTRA_CORTINA_LINHA),
        intent.getStringExtra(EXTRA_CORTINA_TITULO) ?: intent.getStringExtra(EXTRA_TITULO).orEmpty())
    raiz.addView(cortina, FrameLayout.LayoutParams(-1, -1))
    raiz.addView(montarBarra(intent.getStringExtra(EXTRA_TITULO).orEmpty()),
        FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { setMargins(dp(32), 0, dp(32), dp(26)) })
    // A Ilha nos vídeos (03/12/2026): hora e avisos da casa no alto, só enquanto a barra está na tela.
    raiz.addView(br.paulo.tvlauncher.player.PlayerIsland(this).also { it.seguir(barra) }.view,
        FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(Estilo.MARGEM_VERTICAL) })
    aviso = TextView(this).apply {
        textSize = 18f; setTextColor(papel); gravity = Gravity.CENTER; background = vidro(16)
        setPaddingRelative(dp(24), dp(16), dp(24), dp(16)); text = getString(R.string.vod_carregando)
        if (cortina != null) visibility = View.GONE   // a cortina já diz que está abrindo
    }
    raiz.addView(aviso, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
    // Zero tela preta (estudo A, 20/11/2026): até o primeiro quadro, a cena do episódio (ou só o título) em vez do
    // preto com "Carregando". Some com um esmaecer curto quando o vídeo aparece.
    // Legenda em imagem (14/11/2026): desenhada dentro da área do vídeo, por baixo da barra e dos avisos.
    legendaImg = LegendaImagem.Vista(this) { areaVideo().let { v -> android.graphics.Rect(v.left, v.top, v.right, v.bottom) } }
    raiz.addView(legendaImg, 1, FrameLayout.LayoutParams(-1, -1))
    video.addOnLayoutChangeListener(mudouArea)
    // Legenda (11/11/2026): sem o media3-ui ninguém desenhava as falas, e a legenda escolhida no ▼ não aparecia.
    // Texto branco com contorno escuro, embaixo e centrado; acima da barra quando ela aparece.
    legenda = TextView(this).apply {
        textSize = FimDoVideo.LEGENDA_PADRAO.toFloat(); setTextColor(Color.WHITE); gravity = Gravity.CENTER; visibility = View.GONE
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setShadowLayer(8f, 0f, 2f, Color.BLACK)
        setPaddingRelative(dp(18), dp(6), dp(18), dp(6))
        background = GradientDrawable().apply { cornerRadius = dp(br.paulo.tvlauncher.Estilo.RAIO_PEQUENO).toFloat(); setColor(0x8C000000.toInt()) }
    }
    raiz.addView(legenda, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { setMargins(dp(96), 0, dp(96), dp(56)) })
    // Música não tem imagem: sem isto a tela ficava toda preta. Aparece só quando o arquivo não tem faixa de vídeo.
    capaAudio = TextView(this).apply {
        textSize = 30f; setTextColor(papel); gravity = Gravity.CENTER; visibility = View.GONE
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        text = "♪\n" + intent.getStringExtra(EXTRA_TITULO).orEmpty()
    }
    raiz.addView(capaAudio, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER).apply { setMargins(dp(64), 0, dp(64), dp(80)) })
    // Ideia 24: pílula "Pular abertura · OK", embaixo à direita, acima da barra.
    pilulaPular = TextView(this).apply {
        textSize = 18f; setTextColor(papel); visibility = View.GONE; text = getString(R.string.abertura_pular)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setPaddingRelative(dp(22), dp(12), dp(22), dp(12))
        background = GradientDrawable().apply { cornerRadius = dp(br.paulo.tvlauncher.Estilo.RAIO).toFloat(); setColor(0xD9121212.toInt()) }
    }
    raiz.addView(pilulaPular, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, dp(48), dp(170)) })
    // Ideia 6: a segunda legenda fica em cima (a primeira continua embaixo), com o mesmo estilo.
    legenda2 = TextView(this).apply {
        textSize = FimDoVideo.LEGENDA_PADRAO.toFloat(); setTextColor(Color.WHITE); gravity = Gravity.CENTER; visibility = View.GONE
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setShadowLayer(8f, 0f, 2f, Color.BLACK)
        setPaddingRelative(dp(18), dp(6), dp(18), dp(6))
        background = GradientDrawable().apply { cornerRadius = dp(br.paulo.tvlauncher.Estilo.RAIO_PEQUENO).toFloat(); setColor(0x8C000000.toInt()) }
    }
    raiz.addView(legenda2, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { setMargins(dp(96), dp(40), dp(96), 0) })
    // Ideia 3: miniatura acima da barra enquanto ◀ ▶ estão segurados (anda junto com o ponto da barra).
    miniatura = ImageView(this).apply {
        visibility = View.GONE; scaleType = ImageView.ScaleType.FIT_XY
        background = GradientDrawable().apply { setColor(Color.BLACK); setStroke(dp(2), coral) }
        setPaddingRelative(dp(2), dp(2), dp(2), dp(2))
    }
    // Em árabe START é a direita: com margem de início e deslocamento sempre positivo, a miniatura saía da tela andando
    // para a direita (caça 02/12/2026, ângulo idiomas). Agora sem margem lateral; [pedirMiniatura] conta o ponto a partir
    // da borda esquerda e desconta onde START põe a miniatura em cada direção.
    raiz.addView(miniatura, FrameLayout.LayoutParams(dp(tamMiniatura.first), dp(tamMiniatura.second), Gravity.BOTTOM or Gravity.START)
        .apply { setMargins(0, 0, 0, dp(176)) })
    // Ideia 8: quadro técnico, em cima à esquerda.
    infoTec = TextView(this).apply {
        textSize = Estilo.Leitura.DICA; setTextColor(papel); visibility = View.GONE; typeface = Typeface.MONOSPACE
        setPaddingRelative(dp(14), dp(10), dp(14), dp(10)); background = vidro(12)
    }
    raiz.addView(infoTec, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { setMargins(dp(32), dp(28), 0, 0) })
    setContentView(raiz)
}

internal fun VodActivity.montarBarra(t: String): View {
    // B9: a mesma peça da TV ao vivo (PlayerBar). Título em cima, tempo e "termina às" embaixo dele, PAUSADO à direita.
    val b = PlayerBar.montar(this, "")
    barra = b.raiz; titulo = b.titulo; tempo = b.detalhe; estadoBarra = b.estado; progresso = b.progresso
    titulo.text = t
    estadoBarra.setTextColor(Estilo.ATENCAO)
    return barra
}
