package br.paulo.tvlauncher

import br.paulo.tvlauncher.weather.Astronomia
import br.paulo.tvlauncher.weather.WeatherScene
import br.paulo.tvlauncher.weather.photoOf
import br.paulo.tvlauncher.weather.sceneOf
import br.paulo.tvlauncher.weather.shouldSwitch
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Mapa puro do tempo para a foto do fundo "Com o tempo" (plano "Clima", PR 1). Lugar público fixo: o ponto 0°/0°
 * (Golfo da Guiné) no equinócio de março de 2026, onde o sol nasce e se põe perto das 6h e 18h UTC.
 */
class WeatherSceneTest {
    private val LAT = 0.0
    private val LON = 0.0
    private val MEIO_DIA = Instant.parse("2026-03-20T12:00:00Z").toEpochMilli()
    private val MEIA_NOITE = Instant.parse("2026-03-20T00:00:00Z").toEpochMilli()
    private val MIN = 60_000L

    /** Cena de dia (meio-dia no lugar fixo), para isolar a regra do código do tempo. */
    private fun dia(codigo: Int, chovendo: Boolean = false) = sceneOf(codigo, chovendo, MEIO_DIA, LAT, LON)

    @Test fun todoCodigoWmoCaiNumaCenaDeDia() {
        val claros = setOf(0, 1, 2)
        for (c in 0..99) {
            val cena = dia(c)
            val esperado = if (c in claros) WeatherScene.CLEAR_DAY else WeatherScene.OVERCAST_DAY
            assertEquals("código $c", esperado, cena)
        }
    }

    @Test fun gruposDeIconesClimaDaoNublado() {
        val nublados = listOf(3, 45, 48) + (51..57) + (61..67) + (71..77) + (80..82) + (85..86) + (95..99)
        for (c in nublados) assertEquals("código $c", WeatherScene.OVERCAST_DAY, dia(c))
    }

    @Test fun todoCodigoDeNoiteDaNoite() {
        for (c in 0..99) {
            assertEquals("código $c", WeatherScene.NIGHT, sceneOf(c, false, MEIA_NOITE, LAT, LON))
            assertEquals("código $c chovendo", WeatherScene.NIGHT, sceneOf(c, true, MEIA_NOITE, LAT, LON))
        }
    }

    @Test fun semDadoEhDesconhecido() {
        assertEquals(WeatherScene.UNKNOWN, sceneOf(-1, false, MEIO_DIA, LAT, LON))
        assertEquals(WeatherScene.UNKNOWN, sceneOf(-1, true, MEIA_NOITE, LAT, LON))
    }

    @Test fun noiteGanhaDeChuva() {
        assertEquals(WeatherScene.NIGHT, sceneOf(63, true, MEIA_NOITE, LAT, LON))
        assertEquals(WeatherScene.NIGHT, sceneOf(95, false, MEIA_NOITE, LAT, LON))
        assertEquals(WeatherScene.OVERCAST_DAY, sceneOf(63, true, MEIO_DIA, LAT, LON))
    }

    @Test fun chovendoComCodigoZeroEhNublado() {
        assertEquals(WeatherScene.OVERCAST_DAY, dia(0, chovendo = true))
        assertEquals(WeatherScene.OVERCAST_DAY, dia(1, chovendo = true))
        assertEquals(WeatherScene.OVERCAST_DAY, dia(2, chovendo = true))
    }

    /** O corte é o crepúsculo civil (-6°): o sol já abaixo do horizonte, mas acima de -6°, ainda é dia. */
    @Test fun corteEmMenosSeisGraus() {
        var t = Instant.parse("2026-03-20T17:00:00Z").toEpochMilli()
        val fim = Instant.parse("2026-03-20T20:00:00Z").toEpochMilli()
        var primeiroNoite = -1L
        while (t <= fim) {
            if (Astronomia.alturaSol(t, LAT, LON) < -6.0) { primeiroNoite = t; break }
            t += MIN
        }
        assertTrue("o sol passa de -6° no fim da tarde", primeiroNoite > 0)
        val antes = primeiroNoite - MIN
        assertTrue(Astronomia.alturaSol(antes, LAT, LON) >= -6.0)
        assertEquals(WeatherScene.CLEAR_DAY, sceneOf(0, false, antes, LAT, LON))
        assertEquals(WeatherScene.NIGHT, sceneOf(0, false, primeiroNoite, LAT, LON))
        // No equador, no equinócio, -6° chega ~24 min depois do pôr (~18h07 UTC em 0°): confere que é perto das 18h30.
        val pertoDas = Instant.parse("2026-03-20T18:30:00Z").toEpochMilli()
        assertTrue("corte em ${Instant.ofEpochMilli(primeiroNoite)}", kotlin.math.abs(primeiroNoite - pertoDas) < 15 * MIN)

        // Crepúsculo: sol já abaixo do horizonte (entre 0° e -6°) ainda é dia.
        var crepusculo = -1L
        t = Instant.parse("2026-03-20T17:00:00Z").toEpochMilli()
        while (t < primeiroNoite) {
            val h = Astronomia.alturaSol(t, LAT, LON)
            if (h < -1.0 && h > -5.0) { crepusculo = t; break }
            t += MIN
        }
        assertTrue(crepusculo > 0)
        assertEquals(WeatherScene.CLEAR_DAY, sceneOf(0, false, crepusculo, LAT, LON))
    }

    @Test fun seguraQuinzeMinutos() {
        val desde = 1_000_000_000L
        assertFalse(shouldSwitch(WeatherScene.CLEAR_DAY, WeatherScene.OVERCAST_DAY, desde, desde))
        assertFalse(shouldSwitch(WeatherScene.CLEAR_DAY, WeatherScene.OVERCAST_DAY, desde, desde + 15 * MIN - 1))
        assertTrue(shouldSwitch(WeatherScene.CLEAR_DAY, WeatherScene.OVERCAST_DAY, desde, desde + 15 * MIN))
        assertTrue(shouldSwitch(WeatherScene.OVERCAST_DAY, WeatherScene.NIGHT, desde, desde + 60 * MIN))
    }

    @Test fun mesmaCenaNuncaTroca() {
        for (c in WeatherScene.entries) assertFalse(shouldSwitch(c, c, 0L, 10 * 60 * MIN))
    }

    @Test fun saindoDeDesconhecidoTrocaNaHora() {
        for (c in WeatherScene.entries - WeatherScene.UNKNOWN) assertTrue(shouldSwitch(WeatherScene.UNKNOWN, c, 5_000L, 5_000L))
    }

    @Test fun indoParaDesconhecidoNuncaTroca() {
        for (c in WeatherScene.entries - WeatherScene.UNKNOWN) assertFalse(shouldSwitch(c, WeatherScene.UNKNOWN, 0L, 10 * 60 * MIN))
    }

    /** Relógio que voltou (agora antes de desde) não troca: não pode furar os 15 min. */
    @Test fun relogioQueVoltouNaoTroca() {
        assertFalse(shouldSwitch(WeatherScene.CLEAR_DAY, WeatherScene.NIGHT, 10 * 60 * MIN, 0L))
        assertFalse(shouldSwitch(WeatherScene.CLEAR_DAY, WeatherScene.NIGHT, 10 * 60 * MIN, 10 * 60 * MIN - 1))
    }

    /** Índices na ordem de `StripBackground.Choice`: VALE=0, SERRA=1, NOITE=2. */
    @Test fun fotoDeCadaCena() {
        assertEquals(0, photoOf(WeatherScene.CLEAR_DAY))
        assertEquals(0, photoOf(WeatherScene.UNKNOWN))
        assertEquals(1, photoOf(WeatherScene.OVERCAST_DAY))
        assertEquals(2, photoOf(WeatherScene.NIGHT))
        for (c in WeatherScene.entries) assertTrue(photoOf(c) in 0..2)
    }
}
