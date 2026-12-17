package br.paulo.tvlauncher.telas

import android.content.Context
import br.paulo.tvlauncher.Prefs
import br.paulo.tvlauncher.weather.ClimaFontes
import br.paulo.tvlauncher.weather.Localizacao
import br.paulo.tvlauncher.weather.SavedWeather
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * O clima guardado pela HOME (SavedWeather, HOME passo 3 da G, 02/12/2026): as chaves que a previsão, o protetor, o
 * descanso, o fundo "Com o tempo", o painel e o MCP leem continuam com os mesmos nomes e valores de antes.
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34])
class SavedWeatherTest {
    private val ctx get() = org.robolectric.RuntimeEnvironment.getApplication()

    @Test fun mesmasChavesDeAntes() {
        val r = ClimaFontes.Resultado(Localizacao.Ponto(-10.5, -40.25, "teste"), temp = 27, umidade = 61, max = 31, min = 19,
            amanha = listOf(30, 18, 3, 40), codigo = 2, chovendo = false, eDia = true, picoChuva = 35, linha = "Sol", icone = "sol",
            horas = "h", chuvaHoje = 50, chuvaAgora = true)
        SavedWeather.save(ctx, r, "pt-BR", agora = 1234L)
        val c = ctx.getSharedPreferences(Prefs.CLIMA, Context.MODE_PRIVATE)
        assertEquals(27, c.getInt("temp", 0)); assertFalse(c.getBoolean("chovendo", true)); assertEquals(true, c.getBoolean("chuva_agora", false))
        assertEquals(2, c.getInt("codigo", 0)); assertEquals(true, c.getBoolean("eDia", false))
        assertEquals(61, c.getInt("umidade", 0)); assertEquals(50, c.getInt("chuva", 0))
        assertEquals(31, c.getInt("max", 0)); assertEquals(19, c.getInt("min", 0))
        assertEquals(listOf(30, 18, 3, 40), listOf("amanha_max", "amanha_min", "amanha_codigo", "amanha_chuva").map { c.getInt(it, 0) })
        assertEquals(-10.5f, c.getFloat("lat", 0f)); assertEquals(-40.25f, c.getFloat("lon", 0f))
        assertEquals("Sol", c.getString("linha", null)); assertEquals(35, c.getInt("chance", 0))
        assertEquals("h", c.getString("horas", null)); assertEquals("pt-BR", c.getString("idioma", null)); assertEquals(1234L, c.getLong("em", 0L))
    }

    @Test fun chovendoGuardaChanceMenosUmESemUmidadeMenosUm() {
        val r = ClimaFontes.Resultado(Localizacao.Ponto(0.0, 0.0, "teste"), temp = 20, umidade = null, max = 22, min = 18,
            amanha = null, codigo = 61, chovendo = true, eDia = false, picoChuva = 80, linha = "Chuva", icone = "chuva")
        SavedWeather.save(ctx, r, "en", agora = 1L)
        val c = ctx.getSharedPreferences(Prefs.CLIMA, Context.MODE_PRIVATE)
        assertEquals(-1, c.getInt("chance", 0)); assertEquals(-1, c.getInt("umidade", 0))
    }

    @Test fun recentLeDeVoltaOQueSaveGravou() {
        val r = ClimaFontes.Resultado(Localizacao.Ponto(-10.5, -40.25, "teste"), temp = 27, umidade = 61, max = 31, min = 19,
            amanha = null, codigo = 2, chovendo = false, eDia = false, picoChuva = 35, linha = "Sol", icone = "sol", chuvaAgora = true)
        SavedWeather.save(ctx, r, "pt-BR", agora = 10_000L)
        val c = SavedWeather.recent(ctx, "pt-BR", maxIdadeMs = 5_000L, agora = 14_000L)!!
        assertEquals(listOf(27, 31, 19, 2, 35), listOf(c.temp, c.max, c.min, c.codigo, c.chance))
        assertEquals(listOf(false, true, false), listOf(c.chovendo, c.chuvaAgora, c.eDia))
        assertEquals("Sol", c.linha); assertEquals(-10.5, c.lat, 1e-6); assertEquals(-40.25, c.lon, 1e-6)
        assertEquals(null, SavedWeather.recent(ctx, "en", 5_000L, agora = 14_000L)!!.linha)   // outro idioma: sem a linha
        assertEquals(null, SavedWeather.recent(ctx, "pt-BR", 5_000L, agora = 16_000L))   // velho demais
        assertEquals(10_000L, SavedWeather.savedAt(ctx)); assertEquals("pt-BR", SavedWeather.language(ctx)); assertEquals(61, SavedWeather.humidity(ctx))
        SavedWeather.rememberDay(ctx, true)
        assertEquals(true, SavedWeather.recent(ctx, "pt-BR", 5_000L, agora = 14_000L)!!.eDia)
    }

    @Test fun semNadaGuardado() {
        assertEquals(null, SavedWeather.recent(ctx, "pt-BR", Long.MAX_VALUE))
        assertEquals(0L, SavedWeather.savedAt(ctx)); assertEquals(-1, SavedWeather.humidity(ctx))
    }

    @Test fun nowEOLugarSalvoLeemOQueSaveGravou() {
        assertEquals(null, SavedWeather.now(ctx)); assertEquals(null, SavedWeather.savedPlace(ctx))
        val r = ClimaFontes.Resultado(Localizacao.Ponto(-10.5, -40.25, "teste"), temp = 27, umidade = null, max = 31, min = 19,
            amanha = null, codigo = 2, chovendo = true, eDia = false, picoChuva = 35, linha = "Sol", icone = "sol", chuvaHoje = 70, chuvaAgora = true)
        SavedWeather.save(ctx, r, "pt-BR", agora = 5_000L)
        val n = SavedWeather.now(ctx)!!
        assertEquals(listOf<Any?>(5_000L, 27, true, true, 2, false, -1, 70), listOf(n.em, n.temp, n.chovendo, n.chuvaAgora, n.codigo, n.eDia, n.umidade, n.chuvaHoje))
        val (la, lo) = SavedWeather.savedPlace(ctx)!!
        assertEquals(-10.5, la, 1e-6); assertEquals(-40.25, lo, 1e-6)
        // Forecast.topo (previsão, descanso, esmaecer): a medida só vale por 90 min.
        SavedWeather.save(ctx, r, "pt-BR")
        val t = br.paulo.tvlauncher.weather.Forecast.topo(ctx)
        assertEquals(listOf<Any?>(27, true, 2, null), listOf(t.temp, t.chovendo, t.codigo, t.umidade))
        SavedWeather.save(ctx, r, "pt-BR", agora = System.currentTimeMillis() - 91 * 60_000L)
        val v = br.paulo.tvlauncher.weather.Forecast.topo(ctx)
        assertEquals(listOf<Any?>(null, false, null, null), listOf(v.temp, v.chovendo, v.codigo, v.umidade))
    }

    @Test fun buscaSemAmanhaLimpaPrevisaoVelhaDeAmanha() {
        val ponto = Localizacao.Ponto(-10.5, -40.25, "teste")
        val comAmanha = ClimaFontes.Resultado(ponto, temp = 27, umidade = 61, max = 31, min = 19,
            amanha = listOf(30, 18, 3, 40), codigo = 2, chovendo = false, eDia = true, picoChuva = 35, linha = "Sol", icone = "sol")
        SavedWeather.save(ctx, comAmanha, "pt-BR", agora = 1000L)
        assertEquals(30, SavedWeather.tomorrow(ctx)!!.max)
        val semAmanha = ClimaFontes.Resultado(ponto, temp = 27, umidade = 61, max = 31, min = 19,
            amanha = null, codigo = 2, chovendo = false, eDia = true, picoChuva = 35, linha = "Sol", icone = "sol")
        SavedWeather.save(ctx, semAmanha, "pt-BR", agora = 2000L)
        assertEquals(null, SavedWeather.tomorrow(ctx))
    }
}
