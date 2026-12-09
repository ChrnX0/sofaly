package br.paulo.tvlauncher.telas

import android.app.Activity
import android.content.Intent
import android.view.KeyEvent
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.OuvirServico
import br.paulo.tvlauncher.listen.PodcastFeed
import br.paulo.tvlauncher.settings.Extras
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/**
 * O vigia de disco e rede na thread da tela ([VigiaDisco]) nas telas de mídia, USANDO cada uma (caça de ANR/StrictMode,
 * 09/12/2026). O TodaTelaSoltaTest só abre e fecha cada tela sem dados e o DiscoNasTelasTest anda só com as setas; aqui
 * Rádio, Podcasts, o player de podcast, Jogos, "Na rede" e o navegador abrem com dados falsos ([DadosDeTeste]), andam
 * pelas prateleiras, apertam OK (tocar a rádio, abrir o podcast), voltam e saem de uma pausa. Disco ou rede pedidos pelo
 * nosso código na thread da tela fazem o teste falhar, salvo [VigiaDisco.PERMITIDOS]; commit() de preferências também.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class DiscoNasTelasMidiaTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @After fun limpa() { VigiaDisco.desligar(); DadosDeTeste.limpar(); Extras.prefs(app).edit().clear().commit() }

    private fun esperar(ms: Long) = repeat((ms / 200).toInt()) { Thread.sleep(50); ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS) }

    private fun tecla(a: Activity, k: Int) {
        a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, k)); a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, k))
        ShadowLooper.idleMainLooper(300, TimeUnit.MILLISECONDS)
    }

    private val D = KeyEvent.KEYCODE_DPAD_DOWN; private val U = KeyEvent.KEYCODE_DPAD_UP
    private val R = KeyEvent.KEYCODE_DPAD_RIGHT; private val L = KeyEvent.KEYCODE_DPAD_LEFT
    private val OK = KeyEvent.KEYCODE_DPAD_CENTER; private val PLAY = KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE

    /** Usa [cls] com o vigia ligado: abre, [teclas] (o que a pessoa faria), pausa e volta. Devolve o que não é permitido. */
    private fun vigiar(cls: Class<out Activity>, dados: Boolean, teclas: List<Int>, extras: (Intent) -> Unit = {},
                       depois: (Activity) -> Unit = {}): String {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        System.setProperty("https.proxyHost", "127.0.0.1"); System.setProperty("https.proxyPort", "9")
        if (dados) DadosDeTeste.preparar(app, cls.simpleName, "pt")
        val v = VigiaDisco.ligar()
        val c = Robolectric.buildActivity(cls, Intent(app, cls).also(extras)).setup()
        esperar(3000)
        val abrir = v.colher()
        val a = c.get()
        teclas.forEach { if (!a.isFinishing) tecla(a, it) }
        depois(a)
        esperar(1500)
        val usar = v.colher()
        c.pause(); ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS); c.resume(); esperar(1000)
        val voltar = v.colher()
        val commits = HashMap(v.commits)
        VigiaDisco.desligar()
        runCatching { c.pause().stop().destroy() }
        esperar(600)
        return listOf("abrir" to abrir, "usar" to usar, "voltar" to voltar, "commit() de preferências" to commits)
            .map { (f, m) -> f to VigiaDisco.naoPermitidos(m) }.filter { it.second.isNotEmpty() }
            .joinToString("\n") { (f, m) -> "${cls.simpleName} $f:\n" + VigiaDisco.relato(m) }
    }

    private fun confere(r: String) = assertTrue("Disco/rede na thread da tela:\n$r", r.isEmpty())

    /** Prateleiras: ◀ ▶ trocam, ▲ ▼ andam, OK toca/abre, VOLTAR fecha o que abriu. */
    private val cruz = listOf(R, D, D, OK, KeyEvent.KEYCODE_BACK, R, D, R, U, L, L, D, OK, PLAY, PLAY)

    @Test fun radio() = confere(vigiar(br.paulo.tvlauncher.RadioActivity::class.java, dados = true, cruz))
    @Test fun podcasts() = confere(vigiar(br.paulo.tvlauncher.PodcastsActivity::class.java, dados = true, cruz))
    @Test fun jogos() = confere(vigiar(br.paulo.tvlauncher.JogosActivity::class.java, dados = true, listOf(R, D, R, D, U, L, L, D)))
    @Test fun naRede() = confere(vigiar(br.paulo.tvlauncher.MidiaRedeActivity::class.java, dados = false, listOf(D, D, D, R, U, U, D)))
    /**
     * O WebView do Robolectric não carrega páginas, então os retornos dele (que rodam na thread da tela) são chamados
     * aqui como o WebView os chamaria: link clicado, página começando, terminando e um erro, cinco páginas seguidas.
     */
    @Test fun navegador() = confere(vigiar(br.paulo.tvlauncher.BrowserActivity::class.java, dados = false,
        listOf(D, D, R, OK, KeyEvent.KEYCODE_BACK, D, L, U, KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_BACK)) { a ->
        val web = webViewDe(a.window.decorView) ?: error("o navegador não pôs um WebView na tela")
        val cliente = org.robolectric.Shadows.shadowOf(web).webViewClient ?: error("WebView sem cliente")
        (1..5).forEach { n ->
            val url = "https://site$n.exemplo/pagina"
            cliente.shouldOverrideUrlLoading(web, pedido(url))
            cliente.onPageStarted(web, url, null)
            ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS)
            cliente.onPageFinished(web, url)
            ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS)
        }
        esperar(1000)
    })

    private fun webViewDe(v: android.view.View): android.webkit.WebView? = when (v) {
        is android.webkit.WebView -> v
        is android.view.ViewGroup -> (0 until v.childCount).firstNotNullOfOrNull { webViewDe(v.getChildAt(it)) }
        else -> null
    }

    private fun pedido(url: String) = object : android.webkit.WebResourceRequest {
        override fun getUrl() = android.net.Uri.parse(url)
        override fun isForMainFrame() = true
        override fun isRedirect() = false
        override fun hasGesture() = true
        override fun getMethod() = "GET"
        override fun getRequestHeaders() = emptyMap<String, String>()
    }

    @Test fun playerDePodcast() {
        DadosDeTeste.preparar(app, "PodcastsActivity", "pt")
        val ep = PodcastFeed.Episodio("g1", "Episódio de teste", "resumo", System.currentTimeMillis() - 86_400_000L, 1800,
            "https://podcast.exemplo/ep1.mp3", "audio/mpeg", 0, "", false, 0, 1, emptyList(), "")
        val tocando = OuvirServico.EpisodioTocando("https://podcast.exemplo/feed.xml", "Café com Ciência", "", ep)
        confere(vigiar(br.paulo.tvlauncher.PodcastPlayerActivity::class.java, dados = false, listOf(R, R, D, R, R, D, U, U, PLAY, PLAY), extras = {
            it.putExtra("ep", tocando.paraJson())
        }))
    }
}
