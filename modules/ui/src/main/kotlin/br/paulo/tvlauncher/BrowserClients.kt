package br.paulo.tvlauncher

import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.web.BrowserCrash
import br.paulo.tvlauncher.web.BrowserKids
import br.paulo.tvlauncher.web.BrowserRules
import br.paulo.tvlauncher.web.BrowserTabs
import br.paulo.tvlauncher.web.VideoSniffer

// Os clientes do WebView do navegador, tirados de BrowserActivity.kt (refatoração G, fase 5): o que a página pode abrir
// (só http/https, modo infantil, versão de TV), a queda do renderizador, tela cheia, pedido de DRM, janelas JS cortadas
// e a caça dos vídeos da página para o botão "Tocar no Sofaly".

internal fun BrowserActivity.clienteDaPagina() = object : WebViewClient() {
    // Só http/https navegam: "intent:", "file:", "javascript:" e outros esquemas não abrem nada.
    // Link para um site com versão de TV (youtube.com) é trocado pela versão de TV; a página original nem chega ao histórico.
    override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
        val u = r.url.toString()
        if (!BrowserRules.allowed(u)) return true
        // Quadro de dentro de site fora da lista, no modo infantil: não abre, e sem janela (achado F7).
        if (!r.isForMainFrame) return bloqueadoParaCrianca(u)
        if (v === web && ligouSemATelaVer(u)) return true   // modo infantil ligado agora: a tela troca e confere o destino
        if (bloqueadoParaCrianca(u)) { avisarSiteNaoLiberado(u); return true }
        if (BrowserRules.tvVersion(u) != null) { irPara(u); return true }
        if (v === web) ajustarPara(u)
        return false
    }

    // Roda em outra thread: só anota o endereço que a página pediu se for vídeo (m3u8, mpd, mp4, webm). No modo infantil,
    // o quadro (iframe) de um site fora da lista recebe uma página vazia (achado F7): nem ele nem os vídeos dele carregam.
    override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? {
        val u = r.url.toString()
        if (BrowserKids.blocksSubframe(infantil, sitesLiberados, u, r.isForMainFrame, r.requestHeaders)) {
            return WebResourceResponse("text/html", "utf-8", java.io.ByteArrayInputStream(ByteArray(0)))
        }
        if (VideoSniffer.kindOf(u) != null && videos.size < BrowserActivity.MAX_VIDEOS && !videos.contains(u)) {
            videos.add(u)
            runOnUiThread { atualizarBotao() }
        }
        return null
    }

    /**
     * O renderizador da página morreu (página pesada estourou a memória, ou o sistema o matou). Sem isto o padrão do
     * WebView derruba o processo :browser inteiro, com todas as abas (achado F2). Aqui o WebView morto sai, entra um novo
     * (as outras abas e a tela ficam como estão) e a página da aba reabre; caindo de novo logo em seguida
     * ([BrowserCrash]), vai uma vez à página inicial com o aviso e, se até ela cair, fica em branco com o aviso na barra.
     * O relatório `browser_estado` registra render_crash/render_killed. Devolver true é obrigatório: diz ao WebView que
     * a tela cuidou da queda.
     */
    override fun onRenderProcessGone(v: WebView, detail: RenderProcessGoneDetail): Boolean {
        if (v !== web) { destruirWebView(v); return true }
        quedas = BrowserCrash.record(quedas, SystemClock.elapsedRealtime())
        val url = abas.active.url
        relatorio.networkError(-99, if (detail.didCrash()) "render_crash" else "render_killed", true); gravarRelatorio()
        br.paulo.tvlauncher.observer.SofyBusTv.emit(applicationContext, br.paulo.tvlauncher.observer.SofyBus.Source.SOFY,
            "browser_renderer_gone", ok = false)
        trocarWebView()
        val destino = BrowserCrash.reopen(quedas, url, BrowserRules.HOME)
        val aviso = getString(R.string.browser_page_crashed, BrowserRules.siteName(url))
        if (destino == null) { titulo.text = aviso; titulo.setTextColor(Estilo.ERRO); return true }
        if (!BrowserCrash.reload(quedas)) {
            // A página inicial troca o nome na barra: o aviso vai num balão que fica na tela por um tempo.
            android.widget.Toast.makeText(this@clienteDaPagina, aviso, android.widget.Toast.LENGTH_LONG).show()
        }
        irPara(destino)
        return true
    }

    override fun onPageStarted(v: WebView, url: String, favicon: android.graphics.Bitmap?) {
        if (v !== web) return   // WebView que já saiu da tela (troca de aba)
        // POST, voltar/avançar e redirecionamento não passam pelo shouldOverrideUrlLoading: o modo infantil que ligou
        // agora também é visto aqui (achado F1).
        if (BrowserRules.allowed(url) && ligouSemATelaVer(url)) { v.stopLoading(); return }
        // Modo infantil também aqui (revisão 02/12/2026): o shouldOverrideUrlLoading não é chamado para POST (o
        // formulário de um site liberado que envia para outro site abria sem pergunta). about:blank e outros
        // esquemas não passam por aqui como site, senão o próprio about:blank de volta entraria em laço.
        if (BrowserRules.allowed(url) && bloqueadoParaCrianca(url)) {
            paradoEm = url
            v.stopLoading()
            if (v.canGoBack()) v.goBack() else v.loadUrl("about:blank")
            avisarSiteNaoLiberado(url)
            return
        }
        sairDaDigitacao(false)
        // Voltar/avançar do histórico não passa pelo shouldOverrideUrlLoading (achado F6): a letra e a identificação
        // da página chegam aqui. Trocar a identificação no meio do carregamento faz o WebView pedir a página de novo,
        // já com a certa (uma vez só: na segunda ela já confere).
        if (BrowserRules.allowed(url)) ajustarPara(url)
        videos.clear(); atualizarBotao()
        mostrarSite(url)
        abas = BrowserTabs.update(abas, url, "")
        relatorio.pageStarted(url, System.currentTimeMillis()); gravarRelatorio()
    }

    override fun onReceivedError(v: WebView, r: WebResourceRequest, e: android.webkit.WebResourceError) {
        relatorio.networkError(e.errorCode, e.description?.toString().orEmpty(), r.isForMainFrame); if (r.isForMainFrame) gravarRelatorio()
    }

    override fun onReceivedHttpError(v: WebView, r: WebResourceRequest, e: WebResourceResponse) {
        relatorio.httpError(e.statusCode, r.isForMainFrame); if (r.isForMainFrame) gravarRelatorio()
    }

    // Certificado inválido: o padrão do WebView é recusar a página; aqui continua recusando (nunca "continuar assim mesmo") e a barra diz o porquê.
    override fun onReceivedSslError(v: WebView, handler: android.webkit.SslErrorHandler, error: android.net.http.SslError) {
        handler.cancel()
        titulo.text = getString(R.string.browser_ssl_error, BrowserRules.siteName(error.url.orEmpty()))
        titulo.setTextColor(Estilo.ERRO)
    }

    override fun onPageFinished(v: WebView, url: String) {
        if (v !== web) return
        if (BrowserRules.allowed(url) && bloqueadoParaCrianca(url)) {
            // Sofy (lição do #935): site fora da lista que terminou sem ter sido parado é o filtro furado. Vai pelo
            // barramento (este é o processo :browser, que não grava o livro da Sofy), sem o endereço.
            if (url != paradoEm) br.paulo.tvlauncher.observer.SofyBusTv.emit(applicationContext,
                br.paulo.tvlauncher.observer.SofyBus.Source.SOFY, "kids_site_loaded", ok = false)
            return   // a página parada acima não entra no histórico
        }
        procurarVideoNaPagina(v); guardarNoHistorico(url, v.title.orEmpty())
        abas = BrowserTabs.update(abas, url, v.title.orEmpty())
        relatorio.pageFinished(url, v.title.orEmpty(), System.currentTimeMillis()); relatorio.videos(videos.toList()); gravarRelatorio()
    }
}

internal fun BrowserActivity.clienteDeTela() = object : WebChromeClient() {
    override fun onShowCustomView(view: View, cb: CustomViewCallback) {
        telaCheia = view; aoSairDaTelaCheia = cb
        raiz.addView(view, ViewGroup.LayoutParams(-1, -1))
        barra.visibility = View.GONE; cursor.visibility = View.GONE
        relatorio.fullscreen(true); gravarRelatorio()
    }

    override fun onHideCustomView() {
        telaCheia?.let { raiz.removeView(it) }
        telaCheia = null
        aoSairDaTelaCheia?.onCustomViewHidden(); aoSairDaTelaCheia = null
        barra.visibility = View.VISIBLE; cursor.visibility = View.VISIBLE
        relatorio.fullscreen(false); gravarRelatorio()
    }

    override fun onProgressChanged(v: WebView, p: Int) { relatorio.progress(p) }

    // Vídeo com proteção (Netflix, Prime...): só esse pedido é aceito, e só de página https; câmera, microfone e o resto
    // seguem negados. Sem isso o WebView recusa o Widevine em silêncio e o site fica no esqueleto.
    override fun onPermissionRequest(request: android.webkit.PermissionRequest) {
        val drm = android.webkit.PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID
        val https = request.origin.scheme.equals("https", true)
        val libera = https && request.resources.size == 1 && request.resources[0] == drm
        if (libera) request.grant(arrayOf(drm)) else request.deny()
        relatorio.drm(libera); gravarRelatorio()
    }

    // Janelas "alert/confirm/prompt" da página (golpe e propaganda) são fechadas sem mostrar.
    override fun onJsAlert(v: WebView, url: String, message: String, result: JsResult): Boolean { result.cancel(); return true }
    override fun onJsConfirm(v: WebView, url: String, message: String, result: JsResult): Boolean { result.cancel(); return true }
    override fun onJsPrompt(v: WebView, url: String, message: String, default: String?, result: JsPromptResult): Boolean { result.cancel(); return true }
}

/** Lê os `<video>` da página (o endereço pode estar só no HTML, sem pedido de rede visível). */
private fun BrowserActivity.procurarVideoNaPagina(v: WebView) {
    val js = "(function(){try{return Array.prototype.map.call(document.querySelectorAll('video,video source')," +
        "function(e){return e.currentSrc||e.src||''}).join('\\n')}catch(e){return ''}})()"
    v.evaluateJavascript(js) { r ->
        if (v !== web) return@evaluateJavascript
        val texto = runCatching { org.json.JSONTokener(r).nextValue() as? String }.getOrNull().orEmpty()
        texto.split('\n').map { it.trim() }.filter { it.isNotEmpty() && VideoSniffer.kindOf(it) != null }.forEach {
            if (videos.size < BrowserActivity.MAX_VIDEOS && !videos.contains(it)) videos.add(it)
        }
        atualizarBotao()
    }
}

internal fun BrowserActivity.atualizarBotao() {
    botaoVideo.visibility = if (VideoSniffer.find(videos.toList()).isEmpty()) View.GONE else View.VISIBLE
}
