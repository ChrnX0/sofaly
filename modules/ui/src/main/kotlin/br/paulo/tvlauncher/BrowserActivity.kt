package br.paulo.tvlauncher

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import br.paulo.tvlauncher.browser.CursorView
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.web.BrowserFavorites
import br.paulo.tvlauncher.web.BrowserHistory
import br.paulo.tvlauncher.web.BrowserSuggest
import br.paulo.tvlauncher.web.BrowserZoom
import br.paulo.tvlauncher.web.BrowserKids
import br.paulo.tvlauncher.web.BrowserShare
import br.paulo.tvlauncher.web.BrowserTabs
import br.paulo.tvlauncher.panel.QrCodigo
import br.paulo.tvlauncher.family.PinNaTela
import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.web.BrowserCleaner
import br.paulo.tvlauncher.web.BrowserCrash
import br.paulo.tvlauncher.web.BrowserReader
import br.paulo.tvlauncher.web.BrowserRules
import br.paulo.tvlauncher.family.Perfil
import br.paulo.tvlauncher.web.VideoSniffer
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Navegador do Sofaly com player (item 7 do cleanyourtv, 01/12/2026; motor = WebView do sistema, decidido com o Paulo).
 *
 * Porquê: a TV não tem mouse e páginas com vídeo (notícia, TV pública, filme em domínio público) são ruins de usar no
 * controle. Para quê: navegar com um cursor que o direcional move, e mandar o vídeo que a página usa para o nosso
 * player (tela cheia, legenda, retomar de onde parou). Como: [CursorView] + setas (passo em [BrowserRules.cursorStep], a
 * página rola quando o cursor encosta na borda), OK vira toque; o WebViewClient anota cada endereço pedido pela página
 * e [VideoSniffer] diz quais são vídeo; o botão "Tocar no Sofaly" abre o primeiro (HLS antes de MP4) em [VodActivity].
 * Segurança: só http/https navegam ([BrowserRules.allowed]), pop-ups e janelas JS falsas são cortados, certificado inválido
 * nunca é aceito, sem acesso a arquivos da TV.
 *
 * Limites: vídeo com DRM (Netflix, Globoplay) não toca em WebView comum; vídeo que exige cabeçalho (Referer) do site pode
 * não abrir no player. Aberta por enquanto só com adb (`am start -n <pacote>/br.paulo.tvlauncher.BrowserActivity --es url ...`);
 * a entrada na tela inicial vem em outro PR.
 */
class BrowserActivity : Activity() {
    // Roda no :browser: as preferências vão pelo dono, o processo principal (CrossProcessPrefs, revisão 02/12/2026).
    override fun attachBaseContext(base: android.content.Context) = super.attachBaseContext(CrossProcessPrefs.wrap(base))

    private lateinit var raiz: FrameLayout
    private lateinit var web: WebView
    private lateinit var barra: LinearLayout
    private lateinit var cursor: CursorView
    private lateinit var titulo: TextView
    private lateinit var botaoVideo: TextView
    private val videos = CopyOnWriteArrayList<String>()
    private var telaCheia: View? = null
    private var aoSairDaTelaCheia: WebChromeClient.CustomViewCallback? = null
    // Abas (BrowserTabs): só a página da aba ativa fica viva no WebView; as outras guardam o estado aqui, em memória.
    private var abas = BrowserTabs.start(BrowserRules.HOME)
    private val estadosDasAbas = HashMap<Int, Bundle>()
    private lateinit var botaoAbas: TextView
    private var cx = 0f
    private var cy = 0f

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (VigiaAtualizacao.fechada(this)) return   // modo seguro: tela que derrubou esta versão (VigiaAtualizacao)
        fun dp(v: Int) = Estilo.dp(this, v)
        raiz = FrameLayout(this).apply { background = Estilo.fundoTela(context) }

        web = WebView(this).apply {
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                allowFileAccess = false
                allowContentAccess = false
                setSupportMultipleWindows(false)
                javaScriptCanOpenWindowsAutomatically = false
                textZoom = BrowserRules.TEXT_ZOOM   // letra maior para quem vê de longe (a versão de TV de um site usa 100)
            }
            webViewClient = clienteDaPagina()
            webChromeClient = clienteDeTela()
            isFocusable = false   // o foco fica com a barra; o cursor é quem "toca" a página
        }
        raiz.addView(web, FrameLayout.LayoutParams(-1, -1).apply { topMargin = dp(ALTURA_BARRA) })

        titulo = Estilo.tituloTela(this, "").apply { setTextColor(Estilo.TEXTO_3) }
        botaoVideo = Estilo.botao(this, getString(R.string.browser_play)).apply {
            visibility = View.GONE
            setOnClickListener { tocarNoSofaly() }
        }
        botaoAbas = Estilo.botao(this, getString(R.string.browser_tabs, 1), false).apply { setOnClickListener { abrirAbas() } }
        barra = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            // O botão em foco cresce um pouco: sem isto a borda esquerda do "Voltar" saía cortada na margem (TelasTest, 02/12/2026).
            clipChildren = false; clipToPadding = false
            // Margem segura da TV (varredura de design, 01/12/2026): os botões ficavam a 9 dp do topo e a 24 dp dos lados.
            setPaddingRelative(dp(Estilo.MARGEM_LATERAL), dp(Estilo.MARGEM_VERTICAL), dp(Estilo.MARGEM_LATERAL), dp(8))
            addView(Estilo.botao(this@BrowserActivity, getString(R.string.browser_back), false).apply { setOnClickListener { onBackPressed() } })
            addView(Estilo.botao(this@BrowserActivity, getString(R.string.browser_address), false).apply { setOnClickListener { pedirEndereco() } },
                LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(Estilo.E2) })
            addView(Estilo.botao(this@BrowserActivity, getString(R.string.browser_favs), false).apply { setOnClickListener { abrirFavoritos() } },
                LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(Estilo.E2) })
            addView(botaoAbas, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(Estilo.E2) })
            // "Mais" (02/12/2026, achado da varredura): 7 botões em fila passavam dos 960 dp ("Reading mode" saía cortado e "Clean page" nem
            // aparecia). Página inicial, modo leitura e limpar página moram nesta janela; o título (erro de SSL) e o botão de vídeo ficam à vista.
            addView(Estilo.botao(this@BrowserActivity, getString(R.string.ad_mais), false).apply { setOnClickListener { abrirMais() } },
                LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(Estilo.E2) })
            addView(titulo, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(Estilo.E3); marginEnd = dp(Estilo.E2) })
            addView(botaoVideo, LinearLayout.LayoutParams(-2, -2))
        }
        raiz.addView(barra, FrameLayout.LayoutParams(-1, dp(ALTURA_BARRA), Gravity.TOP))

        cursor = CursorView(this)
        raiz.addView(cursor, FrameLayout.LayoutParams(-1, -1))
        setContentView(raiz)
        raiz.post {
            cx = raiz.width / 2f; cy = raiz.height / 2f
            cursor.mover(cx, cy)
        }

        uaPadrao = web.settings.userAgentString
        infantil = PlayerArmazem.parental(this).infantil
        sitesLiberados = BrowserKids.parse(prefsKids().getString("sites", ""))
        val inicio = intent.getStringExtra(EXTRA_URL)?.let { BrowserRules.toUrl(it) } ?: BrowserRules.HOME
        abas = BrowserTabs.start(inicio)
        irPara(inicio)
        // Lição da Sofy (#1005): uma segunda tela do navegador por cima da primeira escondia as abas.
        if (vivas++ > 0) br.paulo.tvlauncher.observer.SofyBusTv.emit(applicationContext, br.paulo.tvlauncher.observer.SofyBus.Source.SOFY, "browser_second_screen", ok = false)
    }

    private var uaPadrao: String = ""

    /** Nome do site na barra; página http (sem cadeado) ganha "Não seguro" em vermelho. */
    private fun mostrarSite(url: String) {
        val site = BrowserRules.siteName(url)
        if (BrowserRules.semCadeado(url)) {
            titulo.text = getString(R.string.browser_insecure, site); titulo.setTextColor(Estilo.ERRO)
        } else {
            titulo.text = site; titulo.setTextColor(Estilo.TEXTO_3)
        }
    }

    // Modo infantil (BrowserKids): lido uma vez ao abrir; o navegador roda em processo próprio e fecha ao sair, então vale a regra de agora.
    private var infantil = false
    private var sitesLiberados: Set<String> = emptySet()
    private fun prefsKids() = getSharedPreferences("browser_kids", MODE_PRIVATE)

    /** No modo infantil, só abre site da lista dos pais; os outros mostram o aviso e os pais liberam com o PIN. */
    /** O último endereço que o modo infantil parou no começo (o onPageFinished dele não é furo). */
    private var paradoEm = ""

    private fun bloqueadoParaCrianca(url: String): Boolean = infantil && !BrowserKids.allows(sitesLiberados, url)

    private fun avisarSiteNaoLiberado(url: String) {
        val site = BrowserKids.host(url) ?: BrowserRules.siteName(url)
        val d = CaixaTv(this).setTitle(getString(R.string.browser_kids_title))
            .setMessage(getString(R.string.browser_kids_msg, site))
            .setPositiveButton(getString(R.string.browser_kids_allow)) { _, _ ->
                PinNaTela.pedir(this, getString(R.string.browser_kids_pin)) {
                    sitesLiberados = BrowserKids.add(sitesLiberados, url)
                    prefsKids().edit().putString("sites", BrowserKids.toJson(sitesLiberados)).apply()
                    irPara(url)
                }
            }
            .setNegativeButton(android.R.string.cancel, null).create()
        d.show()
    }

    /** Letra e identificação certas para a página que vai abrir; usa a versão de TV do site quando ele tem uma. */
    private fun irPara(url: String) {
        val destino = BrowserRules.tvVersion(url) ?: url
        if (bloqueadoParaCrianca(destino)) { avisarSiteNaoLiberado(destino); return }
        web.settings.userAgentString = BrowserRules.userAgentFor(destino) ?: uaPadrao
        web.settings.textZoom = zoomDe(destino)
        web.loadUrl(destino)
    }

    /** Relatório para o adb (`browser_estado`): cada evento da página entra aqui e a linha vai para o cacheDir. */
    private val relatorio = br.paulo.tvlauncher.web.BrowserReport()
    private var avisouMemoria = false
    private fun gravarRelatorio() {
        val pss = runCatching { android.os.Debug.MemoryInfo().also { android.os.Debug.getMemoryInfo(it) }.totalPss.toLong() }.getOrDefault(-1L)
        relatorio.tabs(abas.tabs.size)
        // Lição da Sofy (#993): só a aba ativa vive; o processo passando do teto é aba morta segurando memória.
        if (!avisouMemoria && pss > br.paulo.tvlauncher.observer.SofyLessons.BROWSER_PSS_MB * 1024L) {
            avisouMemoria = true
            br.paulo.tvlauncher.observer.SofyBusTv.emit(applicationContext, br.paulo.tvlauncher.observer.SofyBus.Source.SOFY, "browser_memory_high", ok = false)
        }
        runCatching { java.io.File(cacheDir, br.paulo.tvlauncher.web.BrowserReport.ARQUIVO).writeText(relatorio.line(System.currentTimeMillis(), pss)) }
    }

    private fun clienteDaPagina() = object : WebViewClient() {
        // Só http/https navegam: "intent:", "file:", "javascript:" e outros esquemas não abrem nada.
        // Link para um site com versão de TV (youtube.com) é trocado pela versão de TV; a página original nem chega ao histórico.
        override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
            val u = r.url.toString()
            if (!BrowserRules.allowed(u)) return true
            if (r.isForMainFrame && bloqueadoParaCrianca(u)) { avisarSiteNaoLiberado(u); return true }
            if (r.isForMainFrame && BrowserRules.tvVersion(u) != null) { irPara(u); return true }
            if (r.isForMainFrame) {
                v.settings.userAgentString = BrowserRules.userAgentFor(u) ?: uaPadrao
                v.settings.textZoom = zoomDe(u)
            }
            return false
        }

        // Roda em outra thread: só anota o endereço que a página pediu se for vídeo (m3u8, mpd, mp4, webm).
        override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? {
            val u = r.url.toString()
            if (VideoSniffer.kindOf(u) != null && videos.size < MAX_VIDEOS && !videos.contains(u)) {
                videos.add(u)
                runOnUiThread { atualizarBotao() }
            }
            return null
        }

        override fun onPageStarted(v: WebView, url: String, favicon: android.graphics.Bitmap?) {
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
            videos.clear(); atualizarBotao()
            mostrarSite(url)
            abas = BrowserTabs.update(abas, url, "")
            relatorio.pageStarted(url, System.currentTimeMillis()); gravarRelatorio()
        }

        // O Android matou (ou o motor derrubou) o processo de desenho da página: sem tratar, o app inteiro cai. Devolver true
        // mantém o app vivo; a tela se refaz na mesma página (ou no início se cair de novo em 30 s) com um WebView novo.
        override fun onRenderProcessGone(v: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
            val agora = System.currentTimeMillis()
            val destino = BrowserRules.toUrl(BrowserCrash.reabrir(ultimaQueda, agora, abas.active.url, BrowserRules.HOME))
            ultimaQueda = agora
            relatorio.networkError(-99, if (detail.didCrash()) "render_crash" else "render_killed", true); gravarRelatorio()
            intent.putExtra(EXTRA_URL, destino)
            recreateOnce()
            return true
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

    private fun clienteDeTela() = object : WebChromeClient() {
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
    private fun procurarVideoNaPagina(v: WebView) {
        val js = "(function(){try{return Array.prototype.map.call(document.querySelectorAll('video,video source')," +
            "function(e){return e.currentSrc||e.src||''}).join('\\n')}catch(e){return ''}})()"
        v.evaluateJavascript(js) { r ->
            val texto = runCatching { org.json.JSONTokener(r).nextValue() as? String }.getOrNull().orEmpty()
            texto.split('\n').map { it.trim() }.filter { it.isNotEmpty() && VideoSniffer.kindOf(it) != null }.forEach {
                if (videos.size < MAX_VIDEOS && !videos.contains(it)) videos.add(it)
            }
            atualizarBotao()
        }
    }

    private fun atualizarBotao() {
        botaoVideo.visibility = if (VideoSniffer.find(videos.toList()).isEmpty()) View.GONE else View.VISIBLE
    }

    /** Liga/desliga o modo leitura (texto grande sobre fundo grafite); se a página não tem texto, avisa. */
    private fun alternarLeitura() {
        web.evaluateJavascript(BrowserReader.SCRIPT) { r ->
            if (r?.contains("empty") == true) android.widget.Toast.makeText(this, R.string.browser_reader_empty, android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    /** Esconde banners de cookie, pop-ups e camadas que cobrem a página; se não achou nada, avisa. */
    private fun limparPagina() {
        web.evaluateJavascript(BrowserCleaner.SCRIPT) { r ->
            if (r?.trim('"') == "0") android.widget.Toast.makeText(this, R.string.browser_clean_none, android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    private fun tocarNoSofaly() {
        val v = VideoSniffer.find(videos.toList()).firstOrNull() ?: return
        val site = BrowserRules.siteName(web.url ?: v.url)
        val cab = BrowserRules.refererOf(web.url)?.let { mapOf("Referer" to it, "User-Agent" to web.settings.userAgentString) }.orEmpty()
        VodActivity.abrirUrlComCabecalhos(this, v.url, getString(R.string.browser_video_title, site), cab)
    }

    private fun pedirEndereco() {
        val campo = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI; isSingleLine = true
            hint = getString(R.string.browser_open_hint)
        }
        // Sugestões do perfil (favoritos e histórico) enquanto digita: com o controle, cada letra custa (BrowserSuggest).
        val sugestoes = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val moldura = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPaddingRelative(Estilo.dp(this@BrowserActivity, 20), Estilo.dp(this@BrowserActivity, 8), Estilo.dp(this@BrowserActivity, 20), 0)
            addView(campo, LinearLayout.LayoutParams(-1, -2))
            addView(sugestoes, LinearLayout.LayoutParams(-1, -2))
        }
        var janela: CaixaTv.Janela? = null
        campo.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                sugestoes.removeAllViews()
                BrowserSuggest.sugerir(s?.toString().orEmpty(), favoritos(), historico()).forEach { g ->
                    sugestoes.addView(Estilo.botao(this@BrowserActivity, g.title, false).apply {
                        maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; gravity = Gravity.START or Gravity.CENTER_VERTICAL
                        setOnClickListener { janela?.dismiss(); irPara(g.url) }
                    }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Estilo.dp(this@BrowserActivity, Estilo.E1) })
                }
            }
        })
        val d = CaixaTv(this, android.R.style.Theme_Material_Dialog_Alert).setTitle(getString(R.string.browser_open_title)).setView(moldura)
            .setPositiveButton(android.R.string.ok) { _, _ -> BrowserRules.toUrl(campo.text.toString())?.let { irPara(it) } }
            .setNegativeButton(android.R.string.cancel, null).create()
        janela = d
        CampoTv.enterConfirma(campo, d)
        d.show()
    }

    // ---------------------------------------------------------------- tamanho da letra

    // De cada perfil (mesma chave dos favoritos); um valor por site (BrowserZoom).
    private fun prefsZoom() = getSharedPreferences("browser_zoom", MODE_PRIVATE)
    private fun chaveZoom() = "zoom:" + Perfil.chaveDados(this)
    private fun zoomSalvo(): Map<String, Int> = BrowserZoom.parse(prefsZoom().getString(chaveZoom(), ""))
    private fun zoomDe(url: String): Int = BrowserZoom.para(zoomSalvo(), url)

    /** "A−  Tamanho da letra 125%  A+": muda a página aberta na hora e o site lembra a escolha (só http/https). */
    private fun linhaTamanhoDaLetra(): View {
        val url = web.url.orEmpty()
        val linha = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        if (!BrowserRules.allowed(url)) return linha
        val rotulo = Estilo.texto(this, Estilo.Papel.LEGENDA, "").apply { gravity = Gravity.CENTER }
        fun mostrar() { rotulo.text = getString(R.string.browser_text_size, web.settings.textZoom) }
        fun mudar(maior: Boolean) {
            val novo = BrowserZoom.passo(web.settings.textZoom, maior)
            prefsZoom().edit().putString(chaveZoom(), BrowserZoom.toJson(BrowserZoom.guardar(zoomSalvo(), url, novo))).apply()
            web.settings.textZoom = novo
            mostrar()
        }
        linha.addView(Estilo.botao(this, "A−", false).apply { setOnClickListener { mudar(false) } }, LinearLayout.LayoutParams(-2, -2))
        linha.addView(rotulo, LinearLayout.LayoutParams(0, -2, 1f))
        linha.addView(Estilo.botao(this, "A+", false).apply { setOnClickListener { mudar(true) } }, LinearLayout.LayoutParams(-2, -2))
        mostrar()
        return linha
    }

    // ---------------------------------------------------------------- favoritos

    // De cada perfil (Perfil.chaveDados: "" = compartilhado), como os favoritos de TV e filmes.
    private fun prefsFav() = getSharedPreferences("browser_favs", MODE_PRIVATE)
    private fun chaveFav() = "favs:" + Perfil.chaveDados(this)
    private fun favoritos(): List<BrowserFavorites.Fav> = BrowserFavorites.parse(prefsFav().getString(chaveFav(), ""))
    private fun guardarFavoritos(l: List<BrowserFavorites.Fav>) { prefsFav().edit().putString(chaveFav(), BrowserFavorites.toJson(l)).apply() }

    // Histórico do perfil (BrowserHistory): mesma chave de perfil dos favoritos, outro arquivo de preferências.
    private fun prefsHist() = getSharedPreferences("browser_hist", MODE_PRIVATE)
    private fun chaveHist() = "hist:" + Perfil.chaveDados(this)
    private fun historico(): List<BrowserHistory.Item> = BrowserHistory.parse(prefsHist().getString(chaveHist(), ""))
    private fun guardarNoHistorico(url: String, titulo: String) {
        if (url == "about:blank") return
        val nova = BrowserHistory.add(historico(), url, titulo)
        prefsHist().edit().putString(chaveHist(), BrowserHistory.toJson(nova)).apply()
    }

    private fun abrirHistorico() {
        val coluna = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPaddingRelative(Estilo.dp(this@BrowserActivity, 20), Estilo.dp(this@BrowserActivity, 8), Estilo.dp(this@BrowserActivity, 20), 0)
        }
        var janela: CaixaTv.Janela? = null
        val lista = historico()
        if (lista.isEmpty()) {
            coluna.addView(Estilo.texto(this, Estilo.Papel.LEGENDA, getString(R.string.browser_history_empty)))
        } else {
            coluna.addView(Estilo.botao(this, getString(R.string.browser_history_clear)).apply {
                setOnClickListener { prefsHist().edit().remove(chaveHist()).apply(); janela?.dismiss() }
            }, LinearLayout.LayoutParams(-1, -2))
            lista.forEach { h ->
                coluna.addView(Estilo.botao(this, h.title, false).apply {
                    maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; gravity = Gravity.START or Gravity.CENTER_VERTICAL
                    setOnClickListener { janela?.dismiss(); irPara(h.url) }
                }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Estilo.dp(this@BrowserActivity, Estilo.E1) })
            }
        }
        val d = CaixaTv(this).setTitle(getString(R.string.browser_history)).setView(android.widget.ScrollView(this).apply { addView(coluna) })
            .setNegativeButton(android.R.string.cancel, null).create()
        janela = d
        d.show()
    }

    // ---------------------------------------------------------------- abas

    private fun atualizarBotaoAbas() { botaoAbas.text = getString(R.string.browser_tabs, abas.tabs.size) }

    /** Guarda o estado (histórico de voltar) da página viva antes de ela dar lugar à de outra aba. */
    private fun guardarAbaAtual() { val b = Bundle(); web.saveState(b); estadosDasAbas[abas.activeId] = b }

    /** Põe na tela a aba ativa: restaura o estado guardado; sem ele (ou se o WebView recusar), abre o endereço dela. */
    private fun mostrarAba() {
        val t = abas.active
        web.settings.userAgentString = BrowserRules.userAgentFor(t.url) ?: uaPadrao
        web.settings.textZoom = zoomDe(t.url)
        val guardado = estadosDasAbas.remove(t.id)
        if (guardado == null || web.restoreState(guardado) == null) irPara(t.url)
        atualizarBotaoAbas()
    }

    private fun trocarAba(id: Int) {
        if (id == abas.activeId) return
        guardarAbaAtual(); abas = BrowserTabs.select(abas, id); mostrarAba()
    }

    /**
     * Abrir de fora (adb, atalho, "mandar para a TV") com o navegador já aberto: o endereço vai numa ABA NOVA e as outras ficam
     * (revisão 02/12/2026: antes subia uma segunda tela só com a página nova e as abas pareciam ter sumido). Sem endereço, só volta
     * para a tela. launchMode singleTask no manifesto garante uma única instância.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val pedido = intent.getStringExtra(EXTRA_URL)?.takeIf { it.isNotBlank() }?.let { BrowserRules.toUrl(it) } ?: return
        val nova = BrowserTabs.open(abas, pedido)
        if (nova == null) { irPara(pedido); return }   // no limite de abas, a página atual troca de endereço
        guardarAbaAtual(); abas = nova
        irPara(pedido); atualizarBotaoAbas()
    }

    private fun novaAba() {
        val nova = BrowserTabs.open(abas, BrowserRules.HOME)
        if (nova == null) { android.widget.Toast.makeText(this, getString(R.string.browser_tabs_max, BrowserTabs.MAX), android.widget.Toast.LENGTH_LONG).show(); return }
        guardarAbaAtual(); abas = nova
        irPara(BrowserRules.HOME); atualizarBotaoAbas()
    }

    private fun fecharAba(id: Int) {
        val eraAtiva = id == abas.activeId
        estadosDasAbas.remove(id)
        abas = BrowserTabs.close(abas, id)
        if (eraAtiva) mostrarAba() else atualizarBotaoAbas()
    }

    private fun abrirAbas() {
        val coluna = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPaddingRelative(Estilo.dp(this@BrowserActivity, 20), Estilo.dp(this@BrowserActivity, 8), Estilo.dp(this@BrowserActivity, 20), 0)
        }
        var janela: CaixaTv.Janela? = null
        fun montar() {
            coluna.removeAllViews()
            coluna.addView(Estilo.botao(this, getString(R.string.browser_tabs_new)).apply {
                setOnClickListener { janela?.dismiss(); novaAba() }
            }, LinearLayout.LayoutParams(-1, -2))
            abas.tabs.forEach { t ->
                val linha = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
                linha.addView(Estilo.botao(this, (if (t.id == abas.activeId) "● " else "") + t.title, false).apply {
                    maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; gravity = Gravity.START or Gravity.CENTER_VERTICAL
                    setOnClickListener { janela?.dismiss(); trocarAba(t.id) }
                }, LinearLayout.LayoutParams(0, -2, 1f))
                if (abas.tabs.size > 1) linha.addView(Estilo.botao(this, "✕", false).apply {
                    contentDescription = getString(R.string.browser_tabs_close)
                    setOnClickListener { fecharAba(t.id); montar() }
                }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = Estilo.dp(this@BrowserActivity, Estilo.E2) })
                coluna.addView(linha, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Estilo.dp(this@BrowserActivity, Estilo.E1) })
            }
        }
        montar()
        val d = CaixaTv(this).setTitle(getString(R.string.browser_tabs_title)).setView(android.widget.ScrollView(this).apply { addView(coluna) })
            .setNegativeButton(android.R.string.cancel, null).create()
        janela = d
        d.show()
    }

    /** O QR da página aberta: a câmera do celular abre a mesma página lá. O código é desenhado aqui, nada sai da TV. */
    private fun mandarParaCelular() {
        val texto = BrowserShare.qrText(web.url)
        if (texto == null) {
            android.widget.Toast.makeText(this, if (web.url.isNullOrBlank() || !BrowserRules.allowed(web.url.orEmpty())) R.string.browser_send_phone_none else R.string.browser_send_phone_long, android.widget.Toast.LENGTH_LONG).show()
            return
        }
        val lado = Estilo.dp(this, 260)
        val coluna = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            setPaddingRelative(Estilo.dp(this@BrowserActivity, 20), Estilo.dp(this@BrowserActivity, 8), Estilo.dp(this@BrowserActivity, 20), 0)
            addView(android.widget.ImageView(this@BrowserActivity).apply {
                setImageBitmap(runCatching { QrCodigo.bitmap(texto, lado) }.getOrNull())
            }, LinearLayout.LayoutParams(lado, lado))
            addView(Estilo.texto(this@BrowserActivity, Estilo.Papel.LEGENDA, getString(R.string.browser_send_phone_msg, BrowserRules.siteName(texto))),
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = Estilo.dp(this@BrowserActivity, Estilo.E2) })
        }
        CaixaTv(this).setTitle(getString(R.string.browser_send_phone)).setView(coluna).setNegativeButton(android.R.string.ok, null).create().show()
    }

    /** Janela "Mais": o que não cabe na barra de cima (página inicial, modo leitura, limpar página). */
    private fun abrirMais() {
        var janela: CaixaTv.Janela? = null
        val coluna = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPaddingRelative(Estilo.dp(this@BrowserActivity, 20), Estilo.dp(this@BrowserActivity, 8), Estilo.dp(this@BrowserActivity, 20), 0)
        }
        listOf(R.string.browser_home to { irPara(BrowserRules.HOME) }, R.string.browser_reader to { alternarLeitura() },
            R.string.browser_clean to { limparPagina() }).forEachIndexed { i, (rotulo, acao) ->
            coluna.addView(Estilo.botao(this, getString(rotulo)).apply { setOnClickListener { janela?.dismiss(); acao() } },
                LinearLayout.LayoutParams(-1, -2).apply { if (i > 0) topMargin = Estilo.dp(this@BrowserActivity, Estilo.E1) })
        }
        coluna.addView(linhaTamanhoDaLetra(), LinearLayout.LayoutParams(-1, -2).apply { topMargin = Estilo.dp(this@BrowserActivity, Estilo.E1) })
        val d = CaixaTv(this).setTitle(getString(R.string.ad_mais)).setView(coluna).setNegativeButton(android.R.string.cancel, null).create()
        janela = d
        d.show()
    }

    private fun abrirFavoritos() {
        val atual = web.url?.takeIf { BrowserRules.allowed(it) }
        val coluna = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPaddingRelative(Estilo.dp(this@BrowserActivity, 20), Estilo.dp(this@BrowserActivity, 8), Estilo.dp(this@BrowserActivity, 20), 0)
        }
        var janela: CaixaTv.Janela? = null
        fun montar() {
            coluna.removeAllViews()
            coluna.addView(Estilo.botao(this, getString(R.string.browser_history)).apply {
                setOnClickListener { janela?.dismiss(); abrirHistorico() }
            }, LinearLayout.LayoutParams(-1, -2))
            coluna.addView(Estilo.botao(this, getString(R.string.browser_send_phone)).apply {
                setOnClickListener { janela?.dismiss(); mandarParaCelular() }
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Estilo.dp(this@BrowserActivity, Estilo.E1) })
            val lista = favoritos()
            if (atual != null) {
                val ja = BrowserFavorites.has(lista, atual)
                coluna.addView(Estilo.botao(this, getString(if (ja) R.string.browser_fav_remove else R.string.browser_fav_save)).apply {
                    setOnClickListener {
                        guardarFavoritos(if (ja) BrowserFavorites.remove(lista, atual) else BrowserFavorites.add(lista, atual, web.title.orEmpty()))
                        montar()
                    }
                }, LinearLayout.LayoutParams(-1, -2))
            }
            lista.forEach { f ->
                val linha = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
                linha.addView(Estilo.botao(this, f.title, false).apply {
                    maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; gravity = Gravity.START or Gravity.CENTER_VERTICAL
                    setOnClickListener { janela?.dismiss(); irPara(f.url) }
                }, LinearLayout.LayoutParams(0, -2, 1f))
                linha.addView(Estilo.botao(this, "✕", false).apply {
                    contentDescription = getString(R.string.browser_fav_remove)
                    setOnClickListener { guardarFavoritos(BrowserFavorites.remove(favoritos(), f.url)); montar() }
                }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = Estilo.dp(this@BrowserActivity, Estilo.E2) })
                coluna.addView(linha, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Estilo.dp(this@BrowserActivity, Estilo.E1) })
            }
        }
        montar()
        val rolagem = android.widget.ScrollView(this).apply { addView(coluna) }
        val d = CaixaTv(this).setTitle(getString(R.string.browser_favs)).setView(rolagem)
            .setNegativeButton(android.R.string.cancel, null).create()
        janela = d
        d.show()
    }

    // ---------------------------------------------------------------- cursor

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (!::web.isInitialized || telaCheia != null) return super.dispatchKeyEvent(e)   // vídeo em tela cheia: a página trata as teclas
        when (e.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (e.action == KeyEvent.ACTION_DOWN) mexer(e)
                return true
            }
            // Rolar a página sem andar com o cursor: canal +/−, página +/− e avançar/voltar do controle (a Revisão viu que só
            // o cursor encostado na borda rolava, e quem não sabe disso achava que a seta "não fazia nada").
            KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_MEDIA_REWIND,
            KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                if (e.action == KeyEvent.ACTION_DOWN) {
                    val sobe = e.keyCode == KeyEvent.KEYCODE_CHANNEL_UP || e.keyCode == KeyEvent.KEYCODE_PAGE_UP || e.keyCode == KeyEvent.KEYCODE_MEDIA_REWIND
                    web.scrollBy(0, (raiz.height * 0.7f).toInt() * if (sobe) -1 else 1)
                }
                return true
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) tocar()
                return true
            }
        }
        return super.dispatchKeyEvent(e)
    }

    /** Move o cursor; encostado no fundo, ou logo abaixo da barra com a página já rolada, a seta rola a página (o cursor fica). */
    private fun mexer(e: KeyEvent) {
        val passo = BrowserRules.cursorStep(e.repeatCount)
        var dx = 0; var dy = 0
        when (e.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> dy = -passo
            KeyEvent.KEYCODE_DPAD_DOWN -> dy = passo
            KeyEvent.KEYCODE_DPAD_LEFT -> dx = -passo
            KeyEvent.KEYCODE_DPAD_RIGHT -> dx = passo
        }
        val w = raiz.width.toFloat(); val h = raiz.height.toFloat()
        // Barra de cima (Voltar, Endereço, Início, Favoritos): sem isso o cursor, a 4-6 px por toque, nunca chegava lá.
        // Seta para cima perto do topo (página sem rolagem) teleporta o cursor para a barra; dentro dela, esquerda/direita
        // saltam de botão em botão e para baixo volta à página.
        if (cy < barra.height) {
            when (e.keyCode) {
                KeyEvent.KEYCODE_DPAD_DOWN -> { cy = barra.height + 24f; cursor.mover(cx, cy); return }
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> { saltarNaBarra(dx > 0); return }
                else -> return
            }
        }
        if (dy < 0 && cy <= barra.height + passo * 4 && web.scrollY <= 0) {
            cy = barra.height / 2f; cursor.mover(cx, cy); focarSobOCursor(); return
        }
        val borda = Estilo.dp(this, 72).toFloat()   // perto da borda a seta já rola a página (antes só no último pixel)
        val rolar = (dy < 0 && cy <= barra.height + borda && web.scrollY > 0) ||
            (dy > 0 && cy >= h - borda) ||
            (dx < 0 && cx <= passo && web.scrollX > 0) ||
            (dx > 0 && cx >= w - passo - 1)
        if (rolar) web.scrollBy(dx * 4, dy * 4)
        else {
            cx = (cx + dx).coerceIn(0f, w - 1); cy = (cy + dy).coerceIn(0f, h - 1)
            cursor.mover(cx, cy)
        }
    }

    /** Leva o cursor ao centro do botão seguinte (ou anterior) da barra de cima. */
    private fun saltarNaBarra(paraDireita: Boolean) {
        val centros = (0 until barra.childCount).map { barra.getChildAt(it) }
            .filter { it.visibility == View.VISIBLE && (it.isClickable || it.isFocusable) }
            .map { v -> val l = IntArray(2); v.getLocationInWindow(l); l[0] + v.width / 2f }
            .sorted()
        if (centros.isEmpty()) return
        val alvo = if (paraDireita) centros.firstOrNull { it > cx + 4f } ?: centros.last()
                   else centros.lastOrNull { it < cx - 4f } ?: centros.first()
        cx = alvo; cursor.mover(cx, cy)
        focarSobOCursor()
    }

    /** Dentro da barra, o foco (anel) acompanha o botão sob o cursor; sem isso o anel ficava em "Voltar". */
    private fun focarSobOCursor() {
        for (i in 0 until barra.childCount) {
            val v = barra.getChildAt(i)
            if (v.visibility != View.VISIBLE || !v.isFocusable) continue
            val l = IntArray(2); v.getLocationInWindow(l)
            if (cx >= l[0] && cx <= l[0] + v.width) { v.requestFocus(); return }
        }
    }

    /** OK = um toque no ponto do cursor (vale para a página e para os botões da barra). */
    private fun tocar() {
        val t = SystemClock.uptimeMillis()
        val baixo = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, cx, cy, 0)
        raiz.dispatchTouchEvent(baixo); baixo.recycle()
        raiz.postDelayed({
            val agora = SystemClock.uptimeMillis()
            val cima = MotionEvent.obtain(t, agora, MotionEvent.ACTION_UP, cx, cy, 0)
            raiz.dispatchTouchEvent(cima); cima.recycle()
        }, 60)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            telaCheia != null -> web.webChromeClient?.onHideCustomView()
            ::web.isInitialized && web.canGoBack() -> web.goBack()
            else -> super.onBackPressed()
        }
    }

    override fun onPause() { super.onPause(); if (::web.isInitialized) web.onPause() }
    override fun onResume() { super.onResume(); if (::web.isInitialized) web.onResume() }

    override fun onDestroy() {
        vivas = (vivas - 1).coerceAtLeast(0)
        if (telaCheia != null) runCatching { web.webChromeClient?.onHideCustomView() }   // sair em tela cheia não deixa o callback pendurado
        if (::web.isInitialized) {
            // Solta o que a página segurou antes de destruir: a Revisão mediu o launcher em 270 MB depois de 6 páginas
            // (170 MB sem navegador) e a memória não voltava ao sair da tela.
            runCatching { web.stopLoading(); web.loadUrl("about:blank"); web.clearHistory(); web.clearCache(true); web.clearFormData() }
            raiz.removeView(web); web.removeAllViews(); web.destroy()
        }
        super.onDestroy()
        // A tela roda no processo ":browser": ao fechar de verdade, o processo termina e o Chromium devolve tudo.
        // (Girar a tela não passa por aqui: configChanges já cobre.)
        if (isFinishing) android.os.Process.killProcess(android.os.Process.myPid())
    }

    companion object {
        /** Telas do navegador vivas neste processo (lição #1005). */
        private var vivas = 0
        /** Instante da última queda do motor da página (BrowserCrash): vale para o processo, sobrevive ao recreate(). */
        private var ultimaQueda = 0L
        /** Endereço ou busca para abrir (passa por [BrowserRules.toUrl]). */
        const val EXTRA_URL = "url"
        private const val MAX_VIDEOS = 20
        /** Barra de cima: margem segura de cima (27 dp) + botão (~48) + folga embaixo (8). A página começa logo abaixo. */
        private const val ALTURA_BARRA = Estilo.MARGEM_VERTICAL + 56
    }
}
