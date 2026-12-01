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
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.util.TimeZone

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

    // O nascer/pôr escolhe o dia local pelo fuso padrão da JVM: fixa UTC para o teste não depender da máquina
    // (num fuso a mais de ~6 h de UTC o nascer cairia depois do pôr e todo "dia" viraria noite).
    private val fusoAntes = TimeZone.getDefault()
    @Before fun fusoUtc() { TimeZone.setDefault(TimeZone.getTimeZone("UTC")) }
    @After fun fusoDeVolta() { TimeZone.setDefault(fusoAntes) }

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

    /**
     * A noite da foto é a MESMA do ícone do clima (Astronomia.eDia): a cada minuto de um dia inteiro, NIGHT se e só se
     * não é dia. E a noite chega depois do pôr (margem do crepúsculo), não no pôr.
     */
    @Test fun noiteIgualAoIconeDoClima() {
        var t = Instant.parse("2026-03-20T00:00:00Z").toEpochMilli()
        val fim = t + 24 * 60 * MIN
        var trocas = 0
        var antes: WeatherScene? = null
        while (t < fim) {
            val cena = sceneOf(0, false, t, LAT, LON)
            assertEquals("em ${Instant.ofEpochMilli(t)}", !Astronomia.eDia(t, LAT, LON, true), cena == WeatherScene.NIGHT)
            if (antes != null && antes != cena) trocas++
            antes = cena
            t += MIN
        }
        assertEquals("um amanhecer e um anoitecer", 2, trocas)
        val (_, por) = Astronomia.nascerEPor(Instant.parse("2026-03-20T12:00:00Z").toEpochMilli(), LAT, LON)!!
        assertEquals("logo depois do pôr ainda é dia", WeatherScene.CLEAR_DAY, sceneOf(0, false, por + MIN, LAT, LON))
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
