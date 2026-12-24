package br.paulo.tvlauncher.screensaver

import android.view.View
import android.widget.FrameLayout
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.home.FundoMeu

/**
 * Fotos e vídeos passando no descanso de tela (painel, pasta da rede, pastas da TV), por cima do fundo e por baixo do
 * véu e do texto. Saiu do SleepingHome na fase 5 da refatoração G, sem mudar comportamento: usa a fila da tela, o
 * "solto" e o fundo de baixo do [home].
 */
internal class SleepingStage(private val home: SleepingHome) {
    private val ctx = home.ctx
    private var palco: FrameLayout? = null
    private var midias: List<java.io.File> = emptyList()
    private var naTela: View? = null
    private var indiceMidia = -1
    /**
     * O vídeo deste descanso já foi contado no barramento (HOUSE `sleep_video`): uma vez por descanso. Antes saía um evento a
     * cada vídeo que entrava (um por minuto), e horas de descanso só com vídeos enchiam o registro de 500 linhas, empurrando
     * para fora o `tv_ligou`, o PIN e os alarmes (caça 02/12/2026).
     */
    private var videoContado = false

    fun montarPalco() {
        videoContado = false
        val p = FrameLayout(ctx)
        home.raiz.addView(p, 1, FrameLayout.LayoutParams(-1, -1))
        palco = p
        Fundo.rodar("descanso-midias") {
            val todas = (FotosProtetor.listar(ctx) + VideosProtetor.listar(ctx) + br.paulo.tvlauncher.panel.FotosRede.listar(ctx) +
                br.paulo.tvlauncher.home.FundoMeuDados.candidatos()).let { br.paulo.tvlauncher.home.FundoMeuRegras.semRepetidas(it) }
            val (clipes, imagens) = todas.partition { br.paulo.tvlauncher.home.FundoMeuRegras.tipo(it.name) == br.paulo.tvlauncher.home.FundoMeuRegras.Tipo.VIDEO }
            val l = br.paulo.tvlauncher.home.FundoMeuRegras.ordemDoPalco(imagens, clipes)
            android.util.Log.i("TvLauncher.Descanso", "palco: ${imagens.size} fotos, ${clipes.size} vídeos")
            runCatching { br.paulo.tvlauncher.observer.SofyBusTv.emit(ctx, br.paulo.tvlauncher.observer.SofyBus.Source.HOUSE, "sleep_stage", detail = "videos=${clipes.size}") }
            home.ui.post { if (!home.solto && palco != null) { midias = l; home.ui.post(trocarMidia) } }
        }
    }

    /**
     * Passa para o próximo item (foto, GIF ou vídeo sem som, pelo [FundoMeu]).
     *  - Foto para foto: a próxima é decodificada POR CIMA da atual (invisível, alpha 0) e só quando está pronta faz a
     *    fusão direta de 1,5 s, como a Apple TV e a Google TV; nunca fica preto parado esperando a decodificação. A antiga
     *    é solta logo depois da fusão. São ~8 MB a mais por ~2 s (a foto fica em 1920x1080, sem perder nitidez).
     *  - Com vídeo na troca (SurfaceView não esmaece por alpha de outra view): a atual esmaece até o preto em 1 s, é solta,
     *    e SÓ ENTÃO o próximo entra, como antes (preto de cinema, um item por vez na memória).
     */
    private val trocarMidia = object : Runnable {
        override fun run() {
            val p = palco ?: return
            if (home.solto || midias.isEmpty()) return
            // Um item só: não há o que trocar. Antes o vídeo único apagava e recomeçava do zero a cada minuto.
            if (midias.size == 1 && naTela != null) return
            home.ui.postDelayed(this, FotosProtetor.TROCA_MS)
            val sai = naTela
            if (sai == null) { entrarMidia(p, null); return }
            val proxima = midias[(indiceMidia + 1) % midias.size]
            val comVideo = (sai as? FundoMeu)?.temVideo == true ||
                br.paulo.tvlauncher.home.FundoMeuRegras.tipo(proxima.name) == br.paulo.tvlauncher.home.FundoMeuRegras.Tipo.VIDEO
            if (!comVideo) { entrarMidia(p, sai); return }
            naTela = null
            sai.animate().alpha(0f).setDuration(1000).withEndAction {
                p.removeView(sai); (sai as? br.paulo.tvlauncher.home.FundoVivo)?.soltar()
                if (!home.solto && palco === p) entrarMidia(p, null)
            }.start()
        }
    }

    /** [antiga] != null: fusão direta (a nova vem por cima e a antiga sai quando a fusão acaba). */
    private fun entrarMidia(p: FrameLayout, antiga: View?) {
        indiceMidia = (indiceMidia + 1) % midias.size
        val f = midias[indiceMidia]
        android.util.Log.i("TvLauncher.Descanso", "passa ${f.name}" + if (antiga != null) " (fusão)" else "")
        val entra = FundoMeu(ctx, { bloco -> Fundo.rodar("descanso-midia") { bloco() } }, f).apply { alpha = 0f }
        // Conta quando o 1º quadro APARECEU, não ao criar a camada pelo nome do arquivo: um vídeo que o decodificador recusava
        // contava como tocado e a lição SLEEP_VIDEO_NEVER_PLAYED nunca via o defeito (caça 02/12/2026).
        if (entra.temVideo) entra.aoVideoTocou = {
            if (!videoContado && !home.solto) {
                videoContado = true
                Fundo.rodar("descanso-video") {
                    runCatching { br.paulo.tvlauncher.observer.SofyBusTv.emit(ctx, br.paulo.tvlauncher.observer.SofyBus.Source.HOUSE, "sleep_video") }
                }
            }
        }
        p.addView(entra, FrameLayout.LayoutParams(-1, -1))
        naTela = entra
        var clareou = false
        fun clarear() {
            if (clareou || home.solto || palco !== p) return
            clareou = true
            // Vídeo (SurfaceView) não esmaece por alpha do pai: entra inteiro e o próprio VideoLayer clareia do preto.
            if (entra.temVideo) entra.alpha = 1f
            else entra.animate().alpha(1f).setDuration(1500).withEndAction {
                if (antiga != null && palco === p) { p.removeView(antiga); (antiga as? br.paulo.tvlauncher.home.FundoVivo)?.soltar() }
            }.start()
            if (entra.temVideo && antiga != null) { p.removeView(antiga); (antiga as? br.paulo.tvlauncher.home.FundoVivo)?.soltar() }
        }
        if (entra.temVideo) clarear() else {
            entra.aoPronto = { clarear() }
            home.ui.postDelayed({ clarear() }, 10_000)   // decodificação travada: não deixa a foto de antes parada para sempre
        }
        if (indiceMidia == 0 && home.fundoVivo != null) home.ui.postDelayed({ home.soltarFundoDeBaixo() }, 2500)
    }

    /** O descanso acabou: solta as mídias na tela (o [home] já tirou os recados da fila da tela). */
    fun soltar() {
        palco?.let { p -> for (i in 0 until p.childCount) (p.getChildAt(i) as? br.paulo.tvlauncher.home.FundoVivo)?.soltar(); p.removeAllViews() }
        palco = null; naTela = null
    }
}
