package br.paulo.tvlauncher

import android.content.Intent
import br.paulo.tvlauncher.player.LegendaExterna
import br.paulo.tvlauncher.player.SincronizarFilmes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * Os "Especiais" de uma série são a temporada 0 (rodada final, 24/12/2026). O 0 se perdia no caminho até o player, o
 * episódio virava "filme" com o id da SÉRIE e o Trakt/Simkl marcava como visto o filme que tem esse mesmo número.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
@ConscryptMode(ConscryptMode.Mode.OFF)
class SpecialsScrobbleTest {
    private val ctx get() = RuntimeEnvironment.getApplication()
    @Before fun app() { AppContext.app = ctx }

    private fun alvo(b: LegendaExterna.Busca, idioma: String? = "s:1"): Any? {
        val i = VodLaunch.comBusca(Intent(ctx, VodActivity::class.java).putExtra("url", "http://127.0.0.1:9/a.mkv").putExtra("titulo", "A")
            .putExtra(TvScreens.VOD_EXTRA_TYPE, if (idioma != null) VodActivity.TIPO_EPISODIO else VodActivity.TIPO_FILME).putExtra("idioma", idioma), b)
        val a = Robolectric.buildActivity(VodActivity::class.java, i).setup().get()
        return VodActivity::class.java.declaredMethods.first { it.name.startsWith("getAlvoFora") }.apply { isAccessible = true }.invoke(a)
    }

    @Test fun especialVaiComoEpisodioDaTemporadaZero() {
        val (item, ep) = alvo(LegendaExterna.Busca("Série", temporada = 0, episodio = 3, tmdb = 1399)) as Pair<*, *>
        assertEquals(SincronizarFilmes.Tipo.SERIE, (item as SincronizarFilmes.Item).tipo)
        assertEquals(SincronizarFilmes.Ep(0, 3), ep)
    }

    @Test fun episodioSemNumeroNaoVaiComoFilme() = assertNull(alvo(LegendaExterna.Busca("Série", tmdb = 1399)))

    @Test fun filmeSegueComoFilme() {
        val (item, ep) = alvo(LegendaExterna.Busca("Filme", ano = 2024, tmdb = 603), idioma = null) as Pair<*, *>
        assertEquals(SincronizarFilmes.Tipo.FILME, (item as SincronizarFilmes.Item).tipo)
        assertNull(ep)
    }
}
