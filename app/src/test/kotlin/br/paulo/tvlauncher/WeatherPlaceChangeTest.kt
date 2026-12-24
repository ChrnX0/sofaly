package br.paulo.tvlauncher

import br.paulo.tvlauncher.telas.RedeDeTeste
import br.paulo.tvlauncher.weather.ClimaFontes
import br.paulo.tvlauncher.weather.Forecast
import br.paulo.tvlauncher.weather.LocalClima
import br.paulo.tvlauncher.weather.WeatherHost
import br.paulo.tvlauncher.weather.WeatherSource
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/** Trocou a cidade: o que a memória guardava da cidade antiga (medida do aeroporto, previsão) deixa de valer na hora. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class WeatherPlaceChangeTest {
    private val ctx get() = RuntimeEnvironment.getApplication()
    private val lugar = LocalClima.Lugar("Lugar de teste", -23.55, -46.63, "", "")

    @After fun limpa() { LocalClima.limpar(ctx) }

    @Test fun medidaDoAeroportoDaCidadeAntigaNaoServe() {
        val agora = 100 * 60_000L
        assertTrue(ClimaFontes.medidaServe(agora - 30 * 60_000L, alteradoEm = 0L, agora = agora))
        assertFalse("velha demais", ClimaFontes.medidaServe(agora - 61 * 60_000L, 0L, agora))
        assertFalse("de antes da troca", ClimaFontes.medidaServe(agora - 30 * 60_000L, agora - 10 * 60_000L, agora))
        assertTrue("de depois da troca", ClimaFontes.medidaServe(agora - 5 * 60_000L, agora - 10 * 60_000L, agora))
    }

    @Test fun previsaoDaCidadeAntigaNaoServe() {
        val kind = WeatherHost.kind
        // Formato da Open-Meteo, como os conversores entregam; o índice do ar pode faltar.
        val corpo = javaClass.getResource("/clima/weatherapi-brasilia-ouro-meianoite-c.json")!!.readText()
        WeatherHost.kind = { WeatherSource.Kind.OPEN_METEO }
        RedeDeTeste.ligar { url -> if (url.contains("api.open-meteo.com")) corpo else "{}" }
        try {
            LocalClima.gravar(ctx, lugar)
            Thread.sleep(5)   // a troca e a busca não podem cair no mesmo milissegundo
            assertNotNull(Forecast.load(ctx))
            assertNotNull("do lugar de agora serve", Forecast.recente(ctx))
            Thread.sleep(5)
            LocalClima.gravar(ctx, LocalClima.Lugar("Outro lugar", -30.0, -51.2))
            assertNull("da cidade antiga não serve", Forecast.recente(ctx))
        } finally { WeatherHost.kind = kind; RedeDeTeste.desligar() }
    }
}
