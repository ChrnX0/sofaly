package br.paulo.tvlauncher.telas

import android.app.Activity
import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.GridView
import android.widget.ListView
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.FilmesActivity
import br.paulo.tvlauncher.SeriesActivity
import br.paulo.tvlauncher.player.FimDoVideo
import br.paulo.tvlauncher.player.FonteTv
import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.resources.R
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * A ficha abre com a cópia guardada e troca pela do servidor sem pular nem mover o foco (SavedDetails, 23/12/2026), nas
 * telas de verdade: o servidor de mentira fica preso até o teste soltar, como um provedor lento. Roda com -Ptelas.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class SavedDetailsScreenTest {
    private val ctx: Context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var fonte: FonteTv
    /** O servidor só responde a ficha quando este trinco abre. */
    private val solta = CountDownLatch(1)
    @Volatile private var resposta = "fora do ar"
    @Volatile private var respondeu = 0

    @Before fun antes() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)   // TV: o foco anda com o controle
        ChaveiroDeTeste.instalar()
        fonte = PlayerArmazem.adicionar(ctx, "Casa", FonteTv.TIPO_XTREAM, "http://servidor.invalid:8080", "ana", "s").getOrThrow()
        RedeDeTeste.ligar { u ->
            when {
                "get_vod_info" in u || "get_series_info" in u -> { solta.await(20, TimeUnit.SECONDS); respondeu++; resposta }
                "get_vod_categories" in u || "get_series_categories" in u -> """[{"category_id":"1","category_name":"Drama"}]"""
                "get_vod_streams" in u -> """[{"stream_id":7,"name":"O Farol","category_id":"1","container_extension":"mp4","added":"1700000000"}]"""
                "get_series" in u -> """[{"series_id":9,"name":"A Vila","category_id":"1","last_modified":"1700000000"}]"""
                else -> "[]"
            }
        }
    }

    @After fun depois() { solta.countDown(); RedeDeTeste.desligar() }

    private fun guardar(serie: Boolean, texto: String) {
        val pasta = File(ctx.cacheDir, "fichas").apply { mkdirs() }
        File(pasta, FimDoVideo.nomeFicha(fonte.id, serie, if (serie) "9" else "7")).writeText(texto)
    }

    private fun filme(sinopse: String) = """{"info":{"plot":"$sinopse","genre":"Drama","youtube_trailer":"abcdefghijk"}}"""
    private fun serie(sinopse: String, epsNaT2: Int): String {
        fun ep(t: Int, n: Int) = """{"id":"$t$n","episode_num":$n,"title":"Ep $n","season":$t,"container_extension":"mp4"}"""
        return """{"info":{"plot":"$sinopse"},"episodes":{"1":[${ep(1, 1)},${ep(1, 2)}],"2":[${(1..epsNaT2).joinToString(",") { ep(2, it) }}]}}"""
    }

    private fun ate(oque: String, ok: () -> Boolean) {
        val fim = System.nanoTime() + 15_000_000_000L
        while (System.nanoTime() < fim) { ShadowLooper.idleMainLooper(20, TimeUnit.MILLISECONDS); if (ok()) return; Thread.sleep(10) }
        throw AssertionError("não aconteceu em 15 s: $oque")
    }

    private fun todas(v: View): Sequence<View> = sequence {
        yield(v); if (v is ViewGroup) for (i in 0 until v.childCount) yieldAll(todas(v.getChildAt(i)))
    }
    private fun Activity.tem(texto: String) = todas(window.decorView).any { it is TextView && it.isShown && texto in it.text }
    private fun Activity.acao(marca: String): View? = todas(window.decorView).firstOrNull { it.tag == marca && it.isShown }

    /** Abre a tela, espera o catálogo e dá OK no único pôster. */
    private fun <T : Activity> abrir(c: Class<T>): T {
        val a = Robolectric.buildActivity(c).setup().windowFocusChanged(true).get()
        fun grade() = todas(a.window.decorView).filterIsInstance<GridView>().firstOrNull { it.isShown && it.count == 1 }
        ate("a grade com o título") { grade() != null }
        grade()!!.let { it.requestFocus(); it.performItemClick(it.getChildAt(0), 0, 0) }
        return a
    }

    @Test fun filmeAbreComACopiaETrocaSemMoverOFoco() {
        guardar(false, filme("Sinopse guardada")); resposta = filme("Sinopse nova")
        val a = abrir(FilmesActivity::class.java)
        ate("a cópia com o servidor preso") { a.tem("Sinopse guardada") }
        assertEquals("o servidor ainda não respondeu", 0, respondeu)
        assertFalse(a.tem(a.getString(R.string.filmes_ficha_carregando)))
        assertFalse("não diz que falhou antes de falhar", a.tem(a.getString(R.string.ficha_copia_guardada)))
        val trailer = a.acao("trailer"); assertNotNull(trailer); assertTrue(trailer!!.requestFocus())
        solta.countDown()
        ate("a ficha nova") { a.tem("Sinopse nova") }
        assertEquals("o foco fica na mesma ação", "trailer", a.window.decorView.findFocus()?.tag)
        assertFalse(a.tem("Sinopse guardada"))
    }

    @Test fun respostaIgualNaoRedesenha() {
        guardar(false, filme("Sinopse guardada")); resposta = filme("Sinopse guardada")
        val a = abrir(FilmesActivity::class.java)
        ate("a cópia") { a.tem("Sinopse guardada") }
        ShadowLooper.idleMainLooper(600, TimeUnit.MILLISECONDS)
        val botao = a.acao("assistir")
        solta.countDown()
        ate("a resposta") { respondeu > 0 }
        repeat(20) { Thread.sleep(20); ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS) }
        assertSame("a ficha não foi refeita", botao, a.acao("assistir"))
    }

    @Test fun servidorForaDoArFicaACopiaEDiz() {
        guardar(false, filme("Sinopse guardada"))
        val a = abrir(FilmesActivity::class.java)
        ate("a cópia") { a.tem("Sinopse guardada") }
        solta.countDown()
        ate("o aviso") { a.tem(a.getString(R.string.ficha_copia_guardada)) }
        assertTrue("a cópia continua na tela", a.tem("Sinopse guardada"))
    }

    @Test fun semCopiaTudoComoAntes() {
        resposta = filme("Sinopse nova")
        val a = abrir(FilmesActivity::class.java)
        ate("carregando") { a.tem(a.getString(R.string.filmes_ficha_carregando)) }
        solta.countDown()
        ate("a ficha") { a.tem("Sinopse nova") }
    }

    @Test fun semCopiaEForaDoArDizOErroDeSempre() {
        val a = abrir(FilmesActivity::class.java)
        solta.countDown()
        ate("o erro") { a.tem(a.getString(R.string.rede_erro)) }
        assertFalse(a.tem(a.getString(R.string.ficha_copia_guardada)))
    }

    @Test fun serieMantemOsEpisodiosAbertosQuandoAFichaNovaChega() {
        guardar(true, serie("Vila guardada", 3)); resposta = serie("Vila nova", 4)
        val a = abrir(SeriesActivity::class.java)
        ate("a cópia com o servidor preso") { a.tem("Vila guardada") }
        assertEquals(0, respondeu)
        a.acao("episodios")!!.performClick()
        fun lista() = todas(a.window.decorView).filterIsInstance<ListView>().firstOrNull { it.tag == "eps" && it.isShown }
        ate("os episódios com foco") { lista()?.hasFocus() == true }
        lista()!!.setSelection(1)
        ate("o 2º episódio") { lista()?.selectedItemPosition == 1 }
        solta.countDown()
        ate("a resposta") { respondeu > 0 }
        repeat(30) { Thread.sleep(20); ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS) }
        ate("a lista de novo com foco") { lista()?.hasFocus() == true }
        assertEquals("continua no mesmo episódio", 1, lista()!!.selectedItemPosition)
    }

    @Test fun serieForaDoArFicaACopiaEDiz() {
        guardar(true, serie("Vila guardada", 3))
        val a = abrir(SeriesActivity::class.java)
        ate("a cópia") { a.tem("Vila guardada") }
        solta.countDown()
        ate("o aviso") { a.tem(a.getString(R.string.ficha_copia_guardada)) }
        assertTrue(a.tem("Vila guardada"))
    }
}
