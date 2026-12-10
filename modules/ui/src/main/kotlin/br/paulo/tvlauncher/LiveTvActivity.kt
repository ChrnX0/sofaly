package br.paulo.tvlauncher

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import br.paulo.tvlauncher.web.BrowserCrash
import br.paulo.tvlauncher.web.LiveChannels
import br.paulo.tvlauncher.web.NoClientNavigation

/**
 * TV ao vivo oficial dentro do app (02/12/2026): toca a live que a PRÓPRIA emissora publica no YouTube.
 *
 * Porquê: pôr o sinal de uma emissora no Sofaly exige autorização dela. Para quê: a pessoa vê Record News, CNN Brasil etc.
 * sem sair do nosso app e sem que o Sofaly extraia ou repasse o sinal. Como: o player embutido oficial do YouTube (IFrame
 * Player API) numa página montada por [LiveChannels.embedHtml] e carregada com [LiveChannels.ORIGIN] como origem (é o
 * Referer que o YouTube exige: sem ele o erro é 153). Pelos termos do YouTube nada fica por cima do player: a tela é só o
 * WebView, sem ilha, relógio nem botões. Se o canal não deixa tocar embutido (erros 101/150/153, [LiveChannels.fallsBack]),
 * abre o app do YouTube na mesma live e fecha esta tela.
 *
 * Aberta por enquanto só com adb (`EXTRAS --es o live --es canal record-news`); a lista de canais vem em outro PR.
 * Roda no processo ":browser" (como o navegador): o WebView não devolve memória, e ao fechar o processo termina.
 */
class LiveTvActivity : Activity() {
    // Roda no :browser: as preferências vão pelo dono, o processo principal (CrossProcessPrefs, revisão 02/12/2026).
    override fun attachBaseContext(base: android.content.Context) = super.attachBaseContext(CrossProcessPrefs.wrap(base))

    private var web: WebView? = null
    private var canal: LiveChannels.Channel? = null
    private var raiz: FrameLayout? = null
    /** Quedas recentes do renderizador (BrowserCrash): o player caindo sem parar vai para o app do YouTube, sem laço. */
    private var quedas: List<Long> = emptyList()
    /** Entre onResume e onPause. A resposta do parental chega depois do onResume; fora da tela, o canal espera [aAbrir]. */
    private var retomada = false
    private var aAbrir: LiveChannels.Channel? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (VigiaAtualizacao.fechada(this)) return   // modo seguro: tela que derrubou esta versão (VigiaAtualizacao)
        // Versão da Play: catálogo oficial desligado (PlayPolicy.Power.OFFICIAL_CATALOG, caça 03/12/2026).
        if (!br.paulo.tvlauncher.player.CatalogoOficialConfig.existe()) { finish(); return }
        val c = LiveChannels.byId(intent.getStringExtra(EXTRA_CANAL))
        if (c == null) { finish(); return }
        // Modo infantil: live de emissora de notícia não é categoria infantil (caça 02/12/2026; ver LiveTvListActivity).
        // As regras são um arquivo (parental.json): lidas em Fundo (03/12/2026); o canal só abre depois da resposta.
        Fundo.rodar("live-parental") {
            val infantil = runCatching { br.paulo.tvlauncher.player.PlayerArmazem.parental(this).infantil }.getOrDefault(false)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                // Já saiu da tela (HOME, outra tela) antes da resposta: abre ao voltar, sem tocar som nem abrir o
                // player ou o YouTube por cima de onde a pessoa foi.
                if (infantil) finish() else if (retomada) abrirCanal(c) else aAbrir = c
            }
        }
    }

    private fun abrirCanal(c: LiveChannels.Channel) {
        canal = c
        // Dono bloqueia o player embutido (erro 150 conferido na Sala): vai direto ao app do YouTube, sem tela de erro no meio.
        if (!c.embeds) { abrirNoYoutube(); return }
        raiz = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        setContentView(raiz)
        montar(c)
    }

    /** O WebView com o player embutido do canal; chamado de novo quando o renderizador cai ([cliente]). */
    @SuppressLint("SetJavaScriptEnabled")
    private fun montar(c: LiveChannels.Channel) {
        val w = WebView(this).apply {
            setBackgroundColor(Color.BLACK)
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                allowFileAccess = false
                allowContentAccess = false
                mediaPlaybackRequiresUserGesture = false   // a live começa sozinha, como o YouTube pede para "autoplay" visível
                setSupportMultipleWindows(false)
            }
            // O player do YouTube guarda preferência e idade do espectador em cookie do próprio youtube.com.
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            addJavascriptInterface(Ponte(), "SofalyLive")
            webViewClient = cliente()
            isFocusable = true
        }
        web = w
        raiz?.addView(w, FrameLayout.LayoutParams(-1, -1))
        w.loadDataWithBaseURL(LiveChannels.ORIGIN, LiveChannels.embedHtml(c), "text/html", "utf-8", null)
        w.requestFocus()
    }

    /**
     * Revisão 02/12/2026 (achado F2): sem um WebViewClient com onRenderProcessGone, o renderizador que cai (memória da TV
     * de 2 GB) derruba o processo :browser inteiro, com o navegador junto. Aqui o WebView morto sai e o player volta; caindo
     * de novo logo em seguida ([BrowserCrash]), a live abre no app do YouTube.
     */
    private fun cliente() = object : WebViewClient() {
        /**
         * Antes desta tela ter cliente, o WebView mandava a navegação da página para fora (o "Assistir no YouTube" do player
         * abria o app do YouTube). Mantém isso como o WebView fazia ([NoClientNavigation]): sem toque do usuário e sem
         * redirecionamento a navegação é RECUSADA (revisão 02/12/2026: carregava, e um script da página trocava a live por
         * outra página); "about:" fica no WebView; o resto vira um Intent só para atividades BROWSABLE, sem componente fixo.
         */
        override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
            val url = r.url.toString()
            when (NoClientNavigation.decide(url, r.hasGesture(), r.isRedirect)) {
                NoClientNavigation.Decision.DENY -> return true
                NoClientNavigation.Decision.LOAD -> return false
                NoClientNavigation.Decision.INTENT -> Unit
            }
            val i = runCatching { Intent.parseUri(url, Intent.URI_INTENT_SCHEME) }.getOrNull() ?: return false
            i.addCategory(Intent.CATEGORY_BROWSABLE); i.component = null
            i.selector?.let { it.addCategory(Intent.CATEGORY_BROWSABLE); it.component = null }
            i.putExtra(android.provider.Browser.EXTRA_APPLICATION_ID, packageName)
            return runCatching { startActivity(i); true }.getOrDefault(false)
        }

        override fun onRenderProcessGone(v: WebView, detail: RenderProcessGoneDetail): Boolean {
            raiz?.removeView(v)
            runCatching { v.destroy() }
            if (v !== web) return true
            web = null
            quedas = BrowserCrash.record(quedas, android.os.SystemClock.elapsedRealtime())
            anotarEstado("renderizador-caiu")
            val c = canal
            if (c != null && BrowserCrash.reload(quedas) && !isFinishing) montar(c) else abrirNoYoutube()
            return true
        }
    }

    /**
     * OK e Play/Pause do controle pausam e retomam a live pelo player do YouTube. Fica em dispatchKeyEvent (antes do WebView):
     * em onKeyDown o WebView focado já tinha consumido a tecla e o pause nunca rodava (Revisão, Sala, 02/12/2026).
     */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val k = event.keyCode
        if (k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER || k == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE ||
            k == KeyEvent.KEYCODE_MEDIA_PLAY || k == KeyEvent.KEYCODE_MEDIA_PAUSE) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) web?.evaluateJavascript("alternar()", null)
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    /** Foi para a HOME ou outra tela: o WebView para (senão o som da live continua com a tela fora). */
    override fun onPause() { retomada = false; web?.onPause(); super.onPause() }
    override fun onResume() {
        super.onResume()
        retomada = true
        aAbrir?.let { aAbrir = null; abrirCanal(it); return }
        web?.onResume()
    }

    /** A página avisa o código de erro do player; só os de "não pode embutir" levam ao app do YouTube. */
    private inner class Ponte {
        @JavascriptInterface fun estado(codigo: Int) = anotarEstado(LiveChannels.stateName(codigo))
        @JavascriptInterface fun erro(codigo: Int) {
            anotarEstado("erro-$codigo")
            if (!LiveChannels.fallsBack(codigo)) return
            // Recusa do dono (101/150): a lista lembra e abre direto no app da próxima vez (LiveChannels.opensEmbedded).
            // Thread do JavaScript, não a da tela: commit espera o dono das prefs (CrossProcessPrefs) antes de o processo terminar.
            val c = canal
            if (c != null && LiveChannels.ownerRefuses(codigo)) runCatching {
                getSharedPreferences(Prefs.PLAYER, MODE_PRIVATE).edit().putLong(LiveChannels.refusalKey(c), System.currentTimeMillis()).commit()
            }
            runOnUiThread { abrirNoYoutube() }
        }
    }

    /** O que o player diz de si (tocando, pausado...): vai para o log e para um arquivo que o adb lê (`EXTRAS --es o live_estado`), já que a imagem do YouTube sai preta em foto. */
    private fun anotarEstado(nome: String) {
        android.util.Log.i("TvLauncher.Live", "canal=${canal?.id} estado=$nome")
        runCatching { java.io.File(cacheDir, ESTADO_ARQ).writeText("${canal?.id} $nome ${System.currentTimeMillis()}") }
    }

    private fun abrirNoYoutube() {
        val c = canal ?: return
        runCatching {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(LiveChannels.youtubeAppUri(c))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        finish()
    }

    override fun onDestroy() {
        web?.let { runCatching { it.stopLoading(); it.loadUrl("about:blank"); it.removeAllViews(); it.destroy() } }
        web = null
        super.onDestroy()
        if (isFinishing) android.os.Process.killProcess(android.os.Process.myPid())   // o processo ":browser" devolve tudo ao fechar
    }

    companion object {
        /** Id curto do canal de [LiveChannels.ALL] (ex.: "record-news"). */
        const val EXTRA_CANAL = "canal"
        /** Arquivo (em cacheDir, lido por todos os processos) com "canal estado instante". */
        const val ESTADO_ARQ = "live-estado.txt"
    }
}
