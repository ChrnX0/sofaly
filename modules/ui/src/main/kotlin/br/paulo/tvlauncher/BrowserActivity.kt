package br.paulo.tvlauncher

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Parcel
import android.os.SystemClock
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.RenderProcessGoneDetail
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
import br.paulo.tvlauncher.web.BrowserCrash
import br.paulo.tvlauncher.web.BrowserTyping
import br.paulo.tvlauncher.panel.QrCodigo
import br.paulo.tvlauncher.family.PinNaTela
import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.web.BrowserCleaner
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
        porWebView(criarWebView())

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
        // Uma leitura aqui, antes da primeira página (ela não pode abrir sem saber do modo infantil); depois, a cópia
        // [infantilDisco]/[sitesDisco] é mantida fora da thread da tela (vigia da pasta, onResume, cada navegação).
        lerModoInfantilDoDisco()
        infantil = infantilDisco
        sitesLiberados = sitesDisco
        lerChaveDados()
        // Tela recriada (o Android matou o :browser com o vídeo no player, ou mudou a tela): volta às abas e ao histórico
        // guardados em onSaveInstanceState (achado F4); senão abre o endereço pedido.
        val salvas = savedInstanceState?.let { BrowserTabs.fromJson(it.getString(ESTADO_ABAS)) }
        if (salvas != null) {
            abas = salvas
            // Modo infantil ligado com o :browser morto: o histórico dos pais não volta (revisão 02/12/2026).
            val salvoInfantil = savedInstanceState?.takeIf { it.containsKey(ESTADO_INFANTIL) }?.getBoolean(ESTADO_INFANTIL)
            val historicos = savedInstanceState?.getBundle(ESTADO_HISTORICOS)?.takeIf { BrowserKids.keepSavedHistories(salvoInfantil, infantil) }
            historicos?.keySet()?.forEach { k ->
                val id = k.toIntOrNull() ?: return@forEach
                val b = historicos.getBundle(k) ?: return@forEach
                if (abas.tabs.any { it.id == id }) estadosDasAbas[id] = b
            }
            mostrarAba(novoWebView = false)
        } else {
            val inicio = intent.getStringExtra(EXTRA_URL)?.let { BrowserRules.toUrl(it) } ?: BrowserRules.HOME
            abas = BrowserTabs.start(inicio)
            irPara(inicio)
        }
        vigiarModoInfantil()
        // Lição da Sofy (#1005): uma segunda tela do navegador por cima da primeira escondia as abas.
        if (vivas++ > 0) br.paulo.tvlauncher.observer.SofyBusTv.emit(applicationContext, br.paulo.tvlauncher.observer.SofyBus.Source.SOFY, "browser_second_screen", ok = false)
    }

    private var uaPadrao: String = ""

    /**
     * Um WebView novo, vazio, com as regras do navegador. Porquê (revisão 02/12/2026): cada aba ganha o seu ao aparecer
     * (achado F3: com um só, o histórico de voltar de uma aba vazava para a outra e o restoreState caía num WebView já
     * usado), e o renderizador que caiu é trocado por um novo (achado F2).
     */
    @SuppressLint("SetJavaScriptEnabled")
    private fun criarWebView(): WebView = WebView(this).apply {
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
        // O foco fica com a barra e o cursor "toca" a página; só no modo digitar (BrowserTyping) o WebView pega o foco.
        isFocusable = false
        setOnFocusChangeListener { v, tem -> if (!tem && v === web && digitando) sairDaDigitacao(false) }
    }

    /** Põe [novo] embaixo da barra e do cursor (índice 0), como a página da tela. */
    private fun porWebView(novo: WebView) {
        web = novo
        raiz.addView(novo, 0, FrameLayout.LayoutParams(-1, -1).apply { topMargin = Estilo.dp(this@BrowserActivity, ALTURA_BARRA) })
    }

    /** Tira um WebView da tela e solta o que ele segura (o disco de cache é de todos, fica). */
    private fun destruirWebView(w: WebView) {
        runCatching { w.stopLoading() }
        raiz.removeView(w)
        runCatching { w.removeAllViews(); w.destroy() }
    }

    /** Troca o WebView por um novo e vazio (sem histórico de voltar de outra aba). */
    private fun trocarWebView() {
        sairDaDigitacao(false)
        fecharTelaCheiaSemPagina()
        destruirWebView(web)
        porWebView(criarWebView())
        videos.clear(); atualizarBotao()
    }

    /** Vídeo em tela cheia de um WebView que vai embora: a camada sai e a barra volta, sem esperar a página. */
    private fun fecharTelaCheiaSemPagina() {
        val v = telaCheia ?: return
        raiz.removeView(v); telaCheia = null
        runCatching { aoSairDaTelaCheia?.onCustomViewHidden() }; aoSairDaTelaCheia = null
        barra.visibility = View.VISIBLE; cursor.visibility = View.VISIBLE
    }

    /** Identificação e letra certas para [url] (a versão de TV de um site pede as dela). */
    private fun ajustarPara(url: String) {
        val ua = BrowserRules.userAgentFor(url) ?: uaPadrao
        if (web.settings.userAgentString != ua) web.settings.userAgentString = ua
        web.settings.textZoom = zoomDe(url)
    }

    /** Quedas recentes do renderizador (BrowserCrash): a mesma página caindo sem parar não entra em laço de recarga. */
    private var quedas: List<Long> = emptyList()

    /** Nome do site na barra; página http (sem cadeado) ganha "Não seguro" em vermelho. */
    private fun mostrarSite(url: String) {
        val site = BrowserRules.siteName(url)
        if (BrowserRules.semCadeado(url)) {
            titulo.text = getString(R.string.browser_insecure, site); titulo.setTextColor(Estilo.ERRO)
        } else {
            titulo.text = site; titulo.setTextColor(Estilo.TEXTO_3)
        }
    }

    // Modo infantil (BrowserKids): lido ao abrir e de novo a cada volta à tela, a cada endereço vindo de fora, a cada navegação
    // e troca de aba, e quando o arquivo das regras muda com a tela na frente (achado F1, 02/12/2026: o navegador fica vivo
    // atrás da HOME e do player, e a rotina, o painel ou o perfil da criança ligam o modo nesse meio-tempo ou com ele aberto).
    // @Volatile: o shouldInterceptRequest (quadros de outros sites, achado F7) lê os dois em outra thread.
    @Volatile private var infantil = false
    // A lista mora num arquivo do player (PlayerArmazem.kidsSites, caça 03/12/2026): as Configurações tiram sites dela.
    @Volatile private var sitesLiberados: Set<String> = emptySet()

    /** No modo infantil, só abre site da lista dos pais; os outros mostram o aviso e os pais liberam com o PIN. */
    /** O último endereço que o modo infantil parou no começo (o onPageFinished dele não é furo). */
    private var paradoEm = ""

    private fun bloqueadoParaCrianca(url: String): Boolean = infantil && !BrowserKids.allows(sitesLiberados, url)

    /**
     * Relê o modo infantil e a lista de sites (achado F1). Acabou de ligar: o WebView é trocado por um novo (nada do histórico
     * de voltar dos pais fica para trás), as abas guardadas perdem o histórico e só abre [destino] (a navegação que pedia
     * agora) ou a página atual se estiver na lista. Já estava ligado: a página atual que saiu da lista é parada na hora
     * (com [destino], quem chamou confere o destino). Devolve true quando acabou de ligar (o WebView já é outro).
     */
    private fun atualizarModoInfantil(destino: String? = null): Boolean {
        if (!::web.isInitialized || isDestroyed) return false
        val antes = infantil
        infantil = infantilNoArquivo()
        sitesLiberados = sitesDisco
        val mudou = BrowserKids.change(antes, infantil)
        if (mudou == BrowserKids.Change.OFF) return false
        val atual = web.url.orEmpty()
        if (mudou == BrowserKids.Change.JUST_ON) {
            estadosDasAbas.clear()
            trocarWebView()
            val alvo = destino?.takeIf { BrowserRules.allowed(it) } ?: atual
            val site = BrowserRules.allowed(alvo)
            if (site && !bloqueadoParaCrianca(alvo)) irPara(alvo)
            else { web.loadUrl("about:blank"); if (site) { paradoEm = alvo; avisarSiteNaoLiberado(alvo) } }
            return true
        }
        if (destino == null && BrowserRules.allowed(atual) && atual != paradoEm && bloqueadoParaCrianca(atual)) {
            paradoEm = atual
            web.stopLoading(); web.loadUrl("about:blank")
            avisarSiteNaoLiberado(atual)
        }
        return false
    }

    /**
     * O modo infantil e a lista de sites como estão no arquivo (o processo principal é quem grava). Era lido do disco a cada
     * navegação, na thread da tela (caça 03/12/2026); agora uma cópia, relida fora dela: pelo vigia da pasta (que já roda
     * numa linha própria), no onResume e a cada navegação ([ligouSemATelaVer]).
     */
    @Volatile private var infantilDisco = false
    @Volatile private var sitesDisco: Set<String> = emptySet()

    /** Lê o arquivo (disco): fora da thread da tela, salvo a leitura do onCreate. */
    private fun lerModoInfantilDoDisco() {
        infantilDisco = runCatching { PlayerArmazem.parental(this).infantil }.getOrDefault(infantilDisco)
        sitesDisco = runCatching { PlayerArmazem.kidsSites(this) }.getOrDefault(sitesDisco)
    }

    /** Relê no fundo e aplica na tela ([atualizarModoInfantil]) quando volta. */
    private fun releModoInfantil(destino: String? = null) {
        Fundo.rodar("navegador-infantil") {
            lerModoInfantilDoDisco()
            runOnUiThread { atualizarModoInfantil(destino) }
        }
    }

    private fun infantilNoArquivo(): Boolean = infantilDisco

    /**
     * Nos retornos de navegação do WebView (revisão 02/12/2026, achado F1): o modo infantil ligou e a tela ainda não viu?
     * A troca do WebView não pode acontecer dentro do retorno dele: fica para logo depois, já com o [destino], e quem chamou
     * cancela esta navegação.
     */
    private fun ligouSemATelaVer(destino: String): Boolean {
        if (infantil) return false
        if (!infantilNoArquivo()) {
            // A cópia diz desligado: confere o disco no fundo. Ligou e o vigia não avisou? A página que passou é parada já
            // (atualizarModoInfantil troca o WebView e só abre o destino se estiver liberado).
            Fundo.rodar("navegador-infantil") {
                lerModoInfantilDoDisco()
                if (infantilDisco) runOnUiThread { if (!infantil) atualizarModoInfantil(destino) }
            }
            return false
        }
        raiz.post { atualizarModoInfantil(destino) }
        return true
    }

    /**
     * Vigia da pasta do player (revisão 02/12/2026, achado F1): a rotina, o painel no celular ou o perfil da criança ligam
     * o modo infantil no processo principal com o navegador na frente, sem passar por onResume. O arquivo é trocado por
     * renomeação, e o inotify do sistema avisa este processo também; o aviso chega numa linha própria e vai para a tela.
     * Guardado num campo: um FileObserver sem referência para de vigiar quando o coletor o recolhe.
     */
    private var vigiaParental: android.os.FileObserver? = null

    private fun vigiarModoInfantil() {
        val pasta = runCatching { PlayerArmazem.pasta(this) }.getOrNull() ?: return
        val mascara = android.os.FileObserver.CLOSE_WRITE or android.os.FileObserver.MOVED_TO or android.os.FileObserver.DELETE
        vigiaParental = object : android.os.FileObserver(pasta, mascara) {
            override fun onEvent(event: Int, path: String?) {
                if (!BrowserKids.isRulesFile(path)) return
                lerModoInfantilDoDisco()   // já numa linha própria do vigia, fora da tela
                runOnUiThread { atualizarModoInfantil() }
            }
        }.also { runCatching { it.startWatching() } }
    }

    private fun avisarSiteNaoLiberado(url: String) {
        val site = BrowserKids.host(url) ?: BrowserRules.siteName(url)
        val d = CaixaTv(this).setTitle(getString(R.string.browser_kids_title))
            .setMessage(getString(R.string.browser_kids_msg, site))
            .setPositiveButton(getString(R.string.browser_kids_allow)) { _, _ ->
                PinNaTela.pedir(this, getString(R.string.browser_kids_pin)) {
                    // Parte do disco, não da cópia desta tela: um site tirado nas Configurações não volta junto.
                    sitesLiberados = BrowserKids.add(PlayerArmazem.kidsSites(this), url)
                    PlayerArmazem.setKidsSites(this, sitesLiberados)
                    sitesDisco = sitesLiberados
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
        ajustarPara(destino)
        web.loadUrl(destino)
    }

    /** Relatório para o adb (`browser_estado`): cada evento da página entra aqui e a linha vai para o cacheDir. */
    private val relatorio = br.paulo.tvlauncher.web.BrowserReport()
    private var avisouMemoria = false
    /** Uma medida por vez: os eventos que chegam enquanto ela roda saem juntos na linha dela (escrita com o estado de então). */
    private val relatorioPendente = java.util.concurrent.atomic.AtomicBoolean(false)
    private val filaRelatorio = Fundo.Fila("navegador-relatorio")

    /**
     * A memória (Debug.getMemoryInfo percorre o smaps do processo do WebView: dezenas de ms) e a escrita no cacheDir vão
     * para o fundo (caça 03/12/2026: eram feitas a cada começo e fim de página, na thread da tela). O relatório em si é da
     * thread da tela: a linha é montada nela quando a medida volta, e as escritas saem em fila, na ordem.
     */
    private fun gravarRelatorio() {
        relatorio.tabs(abas.tabs.size)
        if (!relatorioPendente.compareAndSet(false, true)) return
        val cache = cacheDir
        Fundo.rodar("navegador-memoria") {
            val pss = runCatching { android.os.Debug.MemoryInfo().also { android.os.Debug.getMemoryInfo(it) }.totalPss.toLong() }.getOrDefault(-1L)
            runOnUiThread {
                relatorioPendente.set(false)
                relatorio.tabs(abas.tabs.size)
                // Lição da Sofy (#993): só a aba ativa vive; o processo passando do teto é aba morta segurando memória.
                if (!avisouMemoria && pss > br.paulo.tvlauncher.observer.SofyLessons.BROWSER_PSS_MB * 1024L) {
                    avisouMemoria = true
                    br.paulo.tvlauncher.observer.SofyBusTv.emit(applicationContext, br.paulo.tvlauncher.observer.SofyBus.Source.SOFY, "browser_memory_high", ok = false)
                }
                val linha = relatorio.line(System.currentTimeMillis(), pss)
                filaRelatorio.rodar { runCatching { java.io.File(cache, br.paulo.tvlauncher.web.BrowserReport.ARQUIVO).writeText(linha) } }
            }
        }
    }

    private fun clienteDaPagina() = object : WebViewClient() {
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
            if (VideoSniffer.kindOf(u) != null && videos.size < MAX_VIDEOS && !videos.contains(u)) {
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
                android.widget.Toast.makeText(this@BrowserActivity, aviso, android.widget.Toast.LENGTH_LONG).show()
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
    private fun chaveZoom() = "zoom:" + chaveDados()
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
    private fun chaveFav() = "favs:" + chaveDados()
    private fun favoritos(): List<BrowserFavorites.Fav> = BrowserFavorites.parse(prefsFav().getString(chaveFav(), ""))
    private fun guardarFavoritos(l: List<BrowserFavorites.Fav>) { prefsFav().edit().putString(chaveFav(), BrowserFavorites.toJson(l)).apply() }

    // Histórico do perfil (BrowserHistory): mesma chave de perfil dos favoritos, outro arquivo de preferências.
    private fun prefsHist() = getSharedPreferences("browser_hist", MODE_PRIVATE)
    private fun chaveHist() = "hist:" + chaveDados()

    /**
     * A chave do perfil ativo (Perfil.chaveDados lê um arquivo): lida no fundo ao abrir e a cada volta à tela, em vez de a
     * cada página que termina (caça 03/12/2026). Antes de a primeira leitura voltar, lê na hora (uma vez).
     */
    @Volatile private var chaveDadosLida: String? = null
    private fun chaveDados(): String = chaveDadosLida ?: Perfil.chaveDados(this).also { chaveDadosLida = it }
    private fun lerChaveDados() { Fundo.rodar("navegador-perfil") { chaveDadosLida = Perfil.chaveDados(this) } }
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

    /**
     * Põe na tela a aba ativa num WebView novo e vazio (achado F3: o restoreState só é seguro num WebView sem histórico):
     * restaura o estado guardado; sem ele (ou se o WebView recusar), abre o endereço dela. No modo infantil, aba de site fora
     * da lista não restaura: vai pelo [irPara], que mostra o aviso.
     */
    private fun mostrarAba(novoWebView: Boolean = true) {
        val t = abas.active
        if (novoWebView) trocarWebView()
        ajustarPara(t.url)
        val guardado = estadosDasAbas.remove(t.id)
        if (bloqueadoParaCrianca(t.url) || guardado == null || web.restoreState(guardado) == null) irPara(t.url)
        atualizarBotaoAbas()
    }

    private fun trocarAba(id: Int) {
        if (id == abas.activeId) return
        // Modo infantil ligado agora (achado F1): o histórico da aba de agora não é guardado (já foi limpo).
        if (!atualizarModoInfantil()) guardarAbaAtual()
        abas = BrowserTabs.select(abas, id); mostrarAba()
    }

    /**
     * Abrir de fora (adb, atalho, "mandar para a TV") com o navegador já aberto: o endereço vai numa ABA NOVA e as outras ficam
     * (revisão 02/12/2026: antes subia uma segunda tela só com a página nova e as abas pareciam ter sumido). Sem endereço, só volta
     * para a tela. launchMode singleTask no manifesto garante uma única instância.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        atualizarModoInfantil()   // o pedido de fora passa pela regra de agora, não pela de quando a tela abriu (achado F1)
        val pedido = intent.getStringExtra(EXTRA_URL)?.takeIf { it.isNotBlank() }?.let { BrowserRules.toUrl(it) } ?: return
        val nova = BrowserTabs.open(abas, pedido)
        if (nova == null) { irPara(pedido); return }   // no limite de abas, a página atual troca de endereço
        guardarAbaAtual(); abas = nova
        trocarWebView()   // aba nova = WebView novo, sem o histórico de voltar da outra (achado F3)
        irPara(pedido); atualizarBotaoAbas()
    }

    private fun novaAba() {
        val nova = BrowserTabs.open(abas, BrowserRules.HOME)
        if (nova == null) { android.widget.Toast.makeText(this, getString(R.string.browser_tabs_max, BrowserTabs.MAX), android.widget.Toast.LENGTH_LONG).show(); return }
        if (!atualizarModoInfantil()) guardarAbaAtual()
        abas = nova
        trocarWebView()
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
        }
        // O resto segue BrowserTyping.route: fora do modo digitar o direcional é do cursor; dentro, vai para o campo da página.
        val tecla = when (e.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> BrowserTyping.Key.UP
            KeyEvent.KEYCODE_DPAD_DOWN -> BrowserTyping.Key.DOWN
            KeyEvent.KEYCODE_DPAD_LEFT -> BrowserTyping.Key.LEFT
            KeyEvent.KEYCODE_DPAD_RIGHT -> BrowserTyping.Key.RIGHT
            KeyEvent.KEYCODE_DPAD_CENTER -> BrowserTyping.Key.OK
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> BrowserTyping.Key.ENTER
            KeyEvent.KEYCODE_BACK -> BrowserTyping.Key.BACK
            else -> BrowserTyping.Key.OTHER
        }
        return when (BrowserTyping.route(tecla, digitando)) {
            BrowserTyping.Route.MOVE_CURSOR -> { if (e.action == KeyEvent.ACTION_DOWN) mexer(e); true }
            BrowserTyping.Route.TAP -> { if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) tocar(); true }
            BrowserTyping.Route.LEAVE_AND_MOVE -> { if (e.action == KeyEvent.ACTION_DOWN) { sairDaDigitacao(true); mexer(e) }; true }
            BrowserTyping.Route.LEAVE -> { if (e.action == KeyEvent.ACTION_UP && !e.isCanceled) sairDaDigitacao(true); true }
            BrowserTyping.Route.TO_PAGE, BrowserTyping.Route.DEFAULT -> super.dispatchKeyEvent(e)
        }
    }

    // ---------------------------------------------------------------- digitar na página (achado F5)

    /** Modo digitar: o WebView tem o foco, o teclado abre e as teclas vão para o campo da página. */
    private var digitando = false
    private val teclado get() = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager

    /** Depois de um toque na página: o elemento em foco aceita texto? Entra (ou sai) do modo digitar conforme a resposta. */
    private fun conferirCampo() {
        val w = web
        w.evaluateJavascript(BrowserTyping.SCRIPT) { r ->
            if (w !== web) return@evaluateJavascript
            if (BrowserTyping.isEditable(r)) entrarNaDigitacao() else sairDaDigitacao(false)
        }
    }

    private fun entrarNaDigitacao() {
        val w = web
        digitando = true
        w.isFocusableInTouchMode = true   // também liga o focusable
        // Sem foco no WebView as teclas iriam para a barra: fica fora do modo digitar (o cursor segue mandando).
        if (!w.requestFocus()) { digitando = false; w.isFocusable = false; return }
        // O Chromium pediu o teclado no toque, mas o Android recusou (o WebView não tinha foco): pede de novo, agora com foco.
        w.post { if (digitando && w === web) teclado.showSoftInput(w, 0) }
    }

    /** Volta o controle ao cursor: fecha o teclado, solta o foco do WebView (vai para a barra) e, com [blur], tira o foco do campo. */
    private fun sairDaDigitacao(blur: Boolean) {
        if (!digitando) return
        digitando = false
        if (!::web.isInitialized) return
        if (blur) runCatching { web.evaluateJavascript(BrowserTyping.BLUR, null) }
        runCatching { teclado.hideSoftInputFromWindow(web.windowToken, 0) }
        web.isFocusable = false   // desliga também o focusableInTouchMode; o foco volta para um botão da barra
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
        val naPagina = cy >= web.top
        if (!naPagina) sairDaDigitacao(true)   // botão da barra: o cursor volta a mandar
        val t = SystemClock.uptimeMillis()
        val baixo = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, cx, cy, 0)
        raiz.dispatchTouchEvent(baixo); baixo.recycle()
        raiz.postDelayed({
            val agora = SystemClock.uptimeMillis()
            val cima = MotionEvent.obtain(t, agora, MotionEvent.ACTION_UP, cx, cy, 0)
            raiz.dispatchTouchEvent(cima); cima.recycle()
            // Tocou num campo de texto do site? Dá tempo ao Chromium de pôr o foco nele e pergunta (BrowserTyping).
            if (naPagina) raiz.postDelayed({ if (::web.isInitialized && telaCheia == null) conferirCampo() }, 200)
        }, 60)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            telaCheia != null -> web.webChromeClient?.onHideCustomView()
            digitando -> sairDaDigitacao(true)
            ::web.isInitialized && web.canGoBack() -> {
                // Voltar no histórico não passa pelo shouldOverrideUrlLoading: a identificação e a letra da página de
                // destino vão antes (achado F6; sem isto um site comum voltava com a identificação de TV do YouTube).
                paginaAnterior()?.let { ajustarPara(it) }
                web.goBack()
            }
            else -> super.onBackPressed()
        }
    }

    /** O endereço para onde o "voltar" leva, ou null. */
    private fun paginaAnterior(): String? = runCatching {
        val l = web.copyBackForwardList()
        l.getItemAtIndex(l.currentIndex - 1)?.url
    }.getOrNull()?.takeIf { BrowserRules.allowed(it) }

    override fun onPause() { super.onPause(); if (::web.isInitialized) web.onPause() }
    override fun onResume() {
        super.onResume()
        if (!::web.isInitialized) return
        web.onResume()
        atualizarModoInfantil()   // achado F1: os pais podem ter ligado o modo infantil com a tela atrás da HOME ou do player
        releModoInfantil()   // e confere o disco no fundo (a cópia vem do vigia da pasta); o perfil também pode ter mudado
        lerChaveDados()
    }

    /**
     * Guarda as abas e o histórico de cada uma (achado F4): sem isto, o Android matando o :browser com o vídeo no player (ou
     * uma mudança de tela que recria) trazia de volta só o endereço que abriu o navegador. O histórico do WebView entra até
     * [TETO_ESTADO] bytes (a aba ativa primeiro): passar de ~1 MB derruba a tela com TransactionTooLargeException.
     */
    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        if (!::web.isInitialized) return
        out.putString(ESTADO_ABAS, BrowserTabs.toJson(abas))
        out.putBoolean(ESTADO_INFANTIL, infantil)
        val atual = Bundle().also { b -> runCatching { web.saveState(b) } }
        val historicos = Bundle()
        var total = 0
        (listOf(abas.activeId to atual) + estadosDasAbas.entries.map { it.key to it.value }).forEach { (id, b) ->
            val n = tamanho(b)
            if (n <= TETO_ESTADO - total) { historicos.putBundle(id.toString(), b); total += n }
        }
        out.putBundle(ESTADO_HISTORICOS, historicos)
    }

    private fun tamanho(b: Bundle): Int = runCatching {
        val p = Parcel.obtain()
        try { p.writeBundle(b); p.dataSize() } finally { p.recycle() }
    }.getOrDefault(Int.MAX_VALUE)

    override fun onDestroy() {
        vivas = (vivas - 1).coerceAtLeast(0)
        runCatching { vigiaParental?.stopWatching() }; vigiaParental = null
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
        /** Endereço ou busca para abrir (passa por [BrowserRules.toUrl]). */
        const val EXTRA_URL = "url"
        private const val MAX_VIDEOS = 20
        /** Barra de cima: margem segura de cima (27 dp) + botão (~48) + folga embaixo (8). A página começa logo abaixo. */
        private const val ALTURA_BARRA = Estilo.MARGEM_VERTICAL + 56
        private const val ESTADO_ABAS = "browser_abas"
        private const val ESTADO_HISTORICOS = "browser_historicos"
        /** O modo infantil estava ligado quando o estado foi guardado? ([BrowserKids.keepSavedHistories]) */
        private const val ESTADO_INFANTIL = "browser_infantil"
        /** Teto do histórico das abas no estado salvo (o Binder recusa a transação inteira acima de ~1 MB). */
        private const val TETO_ESTADO = 256 * 1024
    }
}
