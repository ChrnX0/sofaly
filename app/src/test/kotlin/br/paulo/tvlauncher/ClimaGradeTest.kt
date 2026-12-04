package br.paulo.tvlauncher

import br.paulo.tvlauncher.weather.ClimaMet
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Revisão de privacidade 04/12/2026: a TV manda ao api.sofaly.tv só o ponto da grade de 0,1° (~11 km), não a
 * coordenada de 4 casas. Os valores esperados saíram do servidor de verdade: `(Math.round(v / 0.1) * 0.1).toFixed(1)`
 * (server/api/src/weather.js, snap), rodado no Node. Se um dia divergirem, o cache do servidor e o da TV deixam de bater.
 */
class ClimaGradeTest {
    @Test fun mesmaContaDoServidor() {
        val esperado = mapOf(
            -23.5505 to "-23.6", -46.6333 to "-46.6", 0.04 to "0.0", -0.04 to "0.0", -0.05 to "0.0", 0.05 to "0.1",
            12.3456 to "12.3", 89.96 to "90.0", -179.95 to "-179.9", 40.7128 to "40.7", -74.006 to "-74.0",
            0.25 to "0.3", 1.25 to "1.3",
        )
        for ((v, g) in esperado) assertEquals("grade($v)", g, ClimaMet.grade(v))
    }

    @Test fun nuncaSaiMaisQueUmaCasaDecimal() {
        for (v in listOf(-23.55049999, 51.5074, -33.8688, 35.6762, 0.0)) {
            val g = ClimaMet.grade(v)
            assertEquals(g, 1, g.substringAfter('.').length)
        }
    }
}
