package br.paulo.tvlauncher

import br.paulo.tvlauncher.home.HomeConstants
import br.paulo.tvlauncher.resources.R
import android.graphics.Bitmap
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import br.paulo.tvlauncher.home.FundoMeuDados
import br.paulo.tvlauncher.network.CasaHA
import br.paulo.tvlauncher.screensaver.WallpaperPlugins
import br.paulo.tvlauncher.settings.Tema
import br.paulo.tvlauncher.image.Images
import br.paulo.tvlauncher.home.assinaturaDoLayout
import br.paulo.tvlauncher.home.recriar

private const val MATCH = android.view.ViewGroup.LayoutParams.MATCH_PARENT

/*
 * A HOME pausada mas à vista (refatoração G, frente A passo 6, 03/12/2026: saiu da MainActivity só mudando de arquivo):
 * a prévia com as Configurações no painel ao lado (refaz a HOME quando a aparência muda), a foto que congela a HOME
 * atrás do vidro e a câmera da campainha no fundo. Extensões da MainActivity no mesmo pacote.
 */

internal fun MainActivity.ligarPrevia() {
    if (aparencia.previaLigada || isFinishing) return
    aparencia.previaLigada = true
    for (n in tarefasPrevia.prefs) getSharedPreferences(n, android.content.Context.MODE_PRIVATE).registerOnSharedPreferenceChangeListener(tarefasPrevia.ouvinte)
    ui.postDelayed(tarefasPrevia.congelar, HomeConstants.CONGELAR_APOS_MS)
}

internal fun MainActivity.desligarPrevia() {
    descongelar()
    if (!aparencia.previaLigada) return
    aparencia.previaLigada = false
    ui.removeCallbacks(tarefasPrevia.tarefa)
    for (n in tarefasPrevia.prefs) getSharedPreferences(n, android.content.Context.MODE_PRIVATE).unregisterOnSharedPreferenceChangeListener(tarefasPrevia.ouvinte)
}

internal fun MainActivity.congelarAtras() {
    if (!aparencia.previaLigada || aparencia.congelada != null || isFinishing || isDestroyed || android.os.Build.VERSION.SDK_INT < 26) return
    val raiz = findViewById<FrameLayout>(android.R.id.content) ?: return
    val alvo = raiz.getChildAt(0) ?: return
    val w = window.decorView.width; val h = window.decorView.height
    if (w <= 0 || h <= 0 || temSurfaceView(alvo)) return
    val bmp = runCatching { Images.create("HomePreview", w, h, android.graphics.Bitmap.Config.ARGB_8888) }.getOrNull() ?: return
    runCatching {
        android.view.PixelCopy.request(window, bmp, { r ->
            if (r != android.view.PixelCopy.SUCCESS || !aparencia.previaLigada || aparencia.congelada != null || isDestroyed) { bmp.recycle(); return@request }
            val foto = ImageView(this).apply { setImageBitmap(bmp); scaleType = ImageView.ScaleType.FIT_XY; isFocusable = false }
            val xy = IntArray(2); raiz.getLocationInWindow(xy)
            raiz.addView(foto, FrameLayout.LayoutParams(w, h))
            foto.translationX = -xy[0].toFloat(); foto.translationY = -xy[1].toFloat()   // posição exata na janela (a foto é da janela inteira, vale em RTL)
            alvo.visibility = View.INVISIBLE
            aparencia.congelada = foto
        }, ui)
    }.onFailure { bmp.recycle() }
}

internal fun MainActivity.temSurfaceView(v: View): Boolean =
    v is android.view.SurfaceView || (v is android.view.ViewGroup && (0 until v.childCount).any { temSurfaceView(v.getChildAt(it)) })

internal fun MainActivity.descongelar() {
    ui.removeCallbacks(tarefasPrevia.congelar)
    val foto = aparencia.congelada ?: return
    aparencia.congelada = null
    val raiz = foto.parent as? FrameLayout
    raiz?.getChildAt(0)?.visibility = View.VISIBLE
    raiz?.removeView(foto)
    ((foto.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap)?.recycle()
}

/** As mesmas perguntas do onResume: algo que a HOME desenhou mudou desde que ela foi montada? */
internal fun MainActivity.aparenciaMudou(): Boolean = motivoDeRecriar() != null

/**
 * O que mudou desde que a HOME foi montada, na ordem em que o onResume pergunta, ou null se nada mudou. Uma fonte só
 * para o onResume (que recria com este motivo) e para a prévia (aparenciaMudou); saiu do onResume na G, 08/12/2026.
 */
internal fun MainActivity.motivoDeRecriar(): String? {
    // O tema agora só troca na tela separada de Configurações do launcher (ConfigLauncherActivity), que não
    // tem como chamar recreate() nesta Activity diretamente — então aqui a gente mesmo percebe a troca ao voltar.
    if (Tema.atual(this) != tema) return "tema"
    // Trocou o idioma (do sistema ou só do launcher): textos já montados (data, destaque) ficavam no antigo.
    if (idiomaAtual() != aparencia.idiomaMontado) return "idioma"
    if ((tema == Tema.MEU || tema == Tema.PLUGIN) && FundoMeuDados.assinatura(this) + "|" + WallpaperPlugins.escolhidoId(this) != aparencia.assinaturaFundo) return "fundo"   // outro arquivo/brilho/plugin
    if (assinaturaDoLayout() != aparencia.assinaturaLayout) return "layout"   // cartões, cruz, alto contraste (16.3) ou letra mudaram
    return null
}

/**
 * Campainha com "câmera no fundo" ligada (BackgroundStyle.doorbell): troca o fundo da tela inicial pela câmera da
 * campainha por 2 min e depois refaz a HOME (volta o fundo de sempre). O aviso por cima continua igual.
 */
internal fun MainActivity.fundoDaCampainha() {
    if (isDestroyed || !br.paulo.tvlauncher.settings.BackgroundStyle.doorbell(this)) return
    val cam = CasaHA.texto(this, CasaHA.CHAVE_CAMERA).takeIf { it.isNotEmpty() } ?: return
    val atual = fundo ?: return
    if (atual is br.paulo.tvlauncher.home.CameraBackground) return
    val pai = atual.parent as? android.view.ViewGroup ?: return
    val i = pai.indexOfChild(atual)
    val novo = br.paulo.tvlauncher.home.CameraBackground(this, cam) { bloco -> rede.execute { bloco() } }
    pai.removeViewAt(i)
    pai.addView(novo, i, FrameLayout.LayoutParams(MATCH, MATCH))
    fundo = novo
    ui.postDelayed({ if (!isDestroyed) recriar("campainha") }, HomeConstants.CAMPAINHA_FUNDO_MS)
}
