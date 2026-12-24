package br.paulo.tvlauncher

import android.app.Activity
import br.paulo.tvlauncher.listen.PodcastBusca
import br.paulo.tvlauncher.telas.RedeDeTeste
import java.lang.reflect.InvocationTargetException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowLooper

/**
 * Duas buscas seguidas na Rádio e nos Podcasts (24/12/2026): a resposta da 1ª, quando demorava mais que a da 2ª, entrava por
 * cima, e a prateleira mostrava a busca antiga. Na Rádio ela voltava até depois de a pessoa ter saído da tela.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
@ConscryptMode(ConscryptMode.Mode.OFF)
class BuscaOuvirForaDeOrdemTest {
    private val pediuLenta = CountDownLatch(1)
    private val soltaLenta = CountDownLatch(1)
    private val lentaRespondeu = CountDownLatch(1)

    @After fun depois() { soltaLenta.countDown(); RedeDeTeste.desligar() }

    private fun esperar(oQue: String, pronto: () -> Boolean) {
        val fim = System.nanoTime() + 10_000_000_000L
        while (!pronto() && fim - System.nanoTime() > 0) { ShadowLooper.idleMainLooper(); Thread.sleep(10) }
        assertTrue(oQue, pronto())
    }

    /** Solta a resposta lenta e dá tempo de ela chegar à tela. */
    private fun soltar() {
        soltaLenta.countDown()
        assertTrue(lentaRespondeu.await(10, TimeUnit.SECONDS))
        repeat(30) { ShadowLooper.idleMainLooper(); Thread.sleep(10) }
    }

    private fun titulo(a: Activity, campo: String) =
        (a.javaClass.getDeclaredField(campo).apply { isAccessible = true }.get(a) as Pair<*, *>?)?.first

    private fun tamanho(a: Activity, campo: String) =
        ((a.javaClass.getDeclaredField(campo).apply { isAccessible = true }.get(a) as Pair<*, *>?)?.second as List<*>?)?.size ?: 0

    private fun chamar(m: java.lang.reflect.Method, alvo: Any?, vararg args: Any?) {
        try { m.apply { isAccessible = true }.invoke(alvo, *args) } catch (e: InvocationTargetException) { throw e.targetException }
    }

    private fun buscarRadio(a: RadioActivity, t: String) = chamar(
        RadioActivity::class.java.declaredMethods.first { it.name.startsWith("buscar") && it.parameterCount == 2 }, a, t,
        { s: String -> "https://$s/json/stations/byname/$t" })

    private fun redeDaRadio() = RedeDeTeste.ligar { u ->
        fun uma(n: String) = """[{"stationuuid":"$n","name":"$n","url_resolved":"https://radio.exemplo/$n","countrycode":"BR","tags":"pop","bitrate":128,"codec":"MP3","favicon":"","lastcheckok":1}]"""
        when {
            u.contains("/json/servers") -> """[{"name":"de1.api.radio-browser.info"}]"""
            u.endsWith("/lenta") -> { pediuLenta.countDown(); soltaLenta.await(20, TimeUnit.SECONDS); uma("lenta").also { lentaRespondeu.countDown() } }
            u.endsWith("/rapida") -> uma("rapida")
            else -> "[]"
        }
    }

    @Test fun radioFicaComAUltimaBusca() {
        redeDaRadio()
        val a = Robolectric.buildActivity(RadioActivity::class.java).setup().get()
        buscarRadio(a, "lenta")
        assertTrue(pediuLenta.await(10, TimeUnit.SECONDS))
        buscarRadio(a, "rapida")
        esperar("a 2ª busca responde") { tamanho(a, "resultado") == 1 }
        soltar()
        assertEquals("rapida", titulo(a, "resultado"))
    }

    @Test fun radioNaoTrazABuscaDeVoltaDepoisDeSair() {
        redeDaRadio()
        val c = Robolectric.buildActivity(RadioActivity::class.java).setup()
        buscarRadio(c.get(), "lenta")
        assertTrue(pediuLenta.await(10, TimeUnit.SECONDS))
        c.pause().stop()
        soltar()
        assertNull("a tela abre limpa na próxima vez", titulo(c.get(), "resultado"))
    }

    @Test fun podcastFicaComAUltimaBusca() {
        RedeDeTeste.ligar { "[]" }
        val a = Robolectric.buildActivity(PodcastsActivity::class.java).setup().get()
        val m = Class.forName("br.paulo.tvlauncher.PodcastsDescobrirKt").declaredMethods.first { it.name == "procurar" }
        fun um(n: String) = listOf(PodcastBusca.Resultado("https://exemplo.invalid/$n.xml", n, "", "", false, emptyList()))
        chamar(m, null, a, "lenta", null, { pediuLenta.countDown(); soltaLenta.await(20, TimeUnit.SECONDS); um("lenta").also { lentaRespondeu.countDown() } })
        assertTrue(pediuLenta.await(10, TimeUnit.SECONDS))
        chamar(m, null, a, "rapida", null, { um("rapida") })
        esperar("a 2ª busca responde") { titulo(a, "resultados") == "rapida" }
        soltar()
        assertEquals("rapida", titulo(a, "resultados"))
    }
}
