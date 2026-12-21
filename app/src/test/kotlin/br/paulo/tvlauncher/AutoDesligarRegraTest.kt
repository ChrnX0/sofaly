package br.paulo.tvlauncher

import br.paulo.tvlauncher.alarm.AutoDesligarRegra
import org.junit.Assert.assertEquals
import org.junit.Test

class AutoDesligarRegraTest {
    private val min = 60_000L

    @Test fun semMidiaContaSoATecla() {
        assertEquals(30 * min, AutoDesligarRegra.prazo(0, 0, 30))
    }

    @Test fun filmeTocandoAdiaOPrazo() {
        // tecla no minuto 0, filme visto tocando no minuto 100: desliga 30 min depois do último som
        assertEquals(130 * min, AutoDesligarRegra.prazo(0, 100 * min, 30))
    }

    @Test fun tvAoVivoEsquecidaApagaNoTeto() {
        // som tocando o tempo todo (visto agora, minuto 300): o teto de 3 h desde a última tecla vence
        assertEquals(180 * min, AutoDesligarRegra.prazo(0, 300 * min, 30))
    }

    @Test fun tempoEscolhidoMaiorQueOTetoVale() {
        assertEquals(240 * min, AutoDesligarRegra.prazo(0, 400 * min, 240))
    }

    @Test fun teclaDepoisDaMidiaReiniciaTudo() {
        assertEquals(80 * min, AutoDesligarRegra.prazo(50 * min, 20 * min, 30))
    }

    // ---- Padrão (11/12/2026): 1 h parada, mas o filme e a TV ao vivo seguem até o teto de 3 h ----

    @Test fun padraoApagaATvParadaEmUmaHora() {
        val padrao = br.paulo.tvlauncher.alarm.AutoOffSetting.DEFAULT_MIN
        // home parada, nada tocou desde a última tecla: 1 h
        assertEquals(60 * min, AutoDesligarRegra.prazo(0, 0, padrao))
        // filme pausado no minuto 40: 1 h depois do último som
        assertEquals(100 * min, AutoDesligarRegra.prazo(0, 40 * min, padrao))
    }

    @Test fun padraoNaoCortaATvAoVivoAntesDoTeto() {
        val padrao = br.paulo.tvlauncher.alarm.AutoOffSetting.DEFAULT_MIN
        // som visto agora (minuto 150): ainda não desliga; o teto de 3 h sem tecla é que vale
        assertEquals(180 * min, AutoDesligarRegra.prazo(0, 150 * min, padrao))
        assertEquals(180 * min, AutoDesligarRegra.prazo(0, 300 * min, padrao))
    }

    // ---- Revisão do #809: som para dormir com timer ----

    @Test fun ruidoComTimerSeguraEReconfereACadaMinuto() {
        val agora = 1_000_000L
        // "Até a noite acabar": 6 h pela frente, mas reconfere em 1 min (parou antes = a conta volta já).
        assertEquals(AutoDesligarRegra.CONFERIR_RUIDO_MS, AutoDesligarRegra.seguraPeloRuido("ruido", true, agora + 6 * 3_600_000L, agora))
        // Faltando 20 s, reconfere logo depois do fim.
        assertEquals(21_000L, AutoDesligarRegra.seguraPeloRuido("ruido", true, agora + 20_000L, agora))
        // Parado, pausado, sem timer ou outro tipo de som: não segura.
        assertEquals(null, AutoDesligarRegra.seguraPeloRuido("ruido", false, agora + 60_000L, agora))
        assertEquals(null, AutoDesligarRegra.seguraPeloRuido("ruido", true, 0L, agora))
        assertEquals(null, AutoDesligarRegra.seguraPeloRuido("radio", true, agora + 60_000L, agora))
        assertEquals(null, AutoDesligarRegra.seguraPeloRuido(null, true, agora + 60_000L, agora))
    }
}
