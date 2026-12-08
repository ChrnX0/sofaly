package br.paulo.tvlauncher

import br.paulo.tvlauncher.alarm.NaoPerturbe
import br.paulo.tvlauncher.network.HouseAlerts
import br.paulo.tvlauncher.network.HouseAlerts.Tipo
import br.paulo.tvlauncher.settings.Extras
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Avisos de segurança por cima dos apps (08/12/2026): quando cada tipo pode aparecer e quando ele dispara. */
class HouseAlertsTest {
    @Test fun idVazioDesligaOTipo() {
        for (t in Tipo.entries) assertTrue(HouseAlerts.idValido(t, ""))
    }

    @Test fun dominioPrecisaCombinarComOTipo() {
        assertTrue(HouseAlerts.idValido(Tipo.PESSOA, "binary_sensor.porta_pessoa"))
        assertTrue(HouseAlerts.idValido(Tipo.ALARME, "alarm_control_panel.casa"))
        assertFalse("luz não é sensor de pessoa", HouseAlerts.idValido(Tipo.PESSOA, "light.sala"))
        assertFalse("sensor não é alarme", HouseAlerts.idValido(Tipo.ALARME, "binary_sensor.porta"))
        assertFalse("id torto", HouseAlerts.idValido(Tipo.PESSOA, "binary_sensor.Porta Pessoa"))
    }

    @Test fun precisaDoInterruptorEDeUmaEntidade() {
        assertTrue(HouseAlerts.ativo(Tipo.PESSOA, true, "binary_sensor.x"))
        assertFalse(HouseAlerts.ativo(Tipo.PESSOA, false, "binary_sensor.x"))
        assertFalse(HouseAlerts.ativo(Tipo.PESSOA, true, ""))
    }

    @Test fun disparaSoNaPassagemParaOEstadoAlvo() {
        val b = HouseAlerts.Borda("triggered")
        assertFalse(b.disparou("disarmed"))
        assertTrue(b.disparou("triggered"))
        assertFalse("a volta de 3 s seguinte não repete", b.disparou("triggered"))
        assertFalse(b.disparou("disarmed"))
        assertTrue("novo disparo depois de voltar", b.disparou("triggered"))
    }

    @Test fun cadaTipoTemSuaChaveEOsNovosNascemDesligados() {
        assertEquals(Tipo.entries.size, Tipo.entries.map { it.chave }.toSet().size)
        assertTrue("campainha já existia: continua ligada", Extras.Chave.AVISO_CAMPAINHA.padrao)
        assertFalse(Extras.Chave.AVISO_PESSOA.padrao)
        assertFalse(Extras.Chave.AVISO_ALARME.padrao)
    }

    @Test fun avisoDeSegurancaPassaPeloNaoPerturbe() {
        assertTrue(NaoPerturbe.passa(NaoPerturbe.Tipo.SEGURANCA))
        assertFalse(NaoPerturbe.passa(NaoPerturbe.Tipo.COMUM))
    }
}
