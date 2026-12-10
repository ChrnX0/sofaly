package br.paulo.tvlauncher

import br.paulo.tvlauncher.home.HomeDesvio
import br.paulo.tvlauncher.home.HomeDesvio.Desvio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Trava contra laço da troca da HOME do launcherx pela nossa (bug de 14/11/2026: 2ª aparição ignorada). */
class HomeDesvioTest {
    @Test fun primeiraVezTrocaJa() {
        assertEquals(Desvio.Agora, HomeDesvio.decidir(10_000, null, 0))
    }

    @Test fun segundaAparicaoLogoDepoisConfereQuandoATravaVencer() {
        // Caso da Sala: nossa HOME aberta em t=0 e a do Google volta 800 ms depois. Antes: ignorada para sempre.
        assertEquals(Desvio.Depois(700), HomeDesvio.decidir(10_800, 10_000, 1))
    }

    @Test fun depoisDoIntervaloTrocaJa() {
        assertEquals(Desvio.Agora, HomeDesvio.decidir(11_500, 10_000, 1))
    }

    @Test fun algoReabrindoSemParar_desiste() {
        assertEquals(Desvio.Desiste, HomeDesvio.decidir(50_000, 40_000, HomeDesvio.MAX_DESVIOS_NA_JANELA))
    }

    // Depois de instalar com a tela acesa (v457540, 14/11): a HOME do Google subiu com o nosso processo morto.
    @Test fun aposAtualizar_launcherxNaFrenteTroca() {
        assertEquals(HomeDesvio.AposAtualizar.TROCAR, HomeDesvio.depoisDeAtualizar(true, "com.google.android.apps.tv.launcherx", 3))
    }

    @Test fun aposAtualizar_outroAppNaFrenteNaoMexe() {
        assertEquals(HomeDesvio.AposAtualizar.DEIXAR, HomeDesvio.depoisDeAtualizar(true, "com.netflix.ninja", 0))
        assertEquals(HomeDesvio.AposAtualizar.DEIXAR, HomeDesvio.depoisDeAtualizar(true, "br.paulo.tvlauncher", 0))
    }

    @Test fun aposAtualizar_esperaOServicoEDesisteNoLimite() {
        assertEquals(HomeDesvio.AposAtualizar.ESPERAR, HomeDesvio.depoisDeAtualizar(false, null, 0))
        assertEquals(HomeDesvio.AposAtualizar.ESPERAR, HomeDesvio.depoisDeAtualizar(true, null, 2))
        assertEquals(HomeDesvio.AposAtualizar.DEIXAR,
            HomeDesvio.depoisDeAtualizar(false, null, HomeDesvio.TENTATIVAS_APOS_ATUALIZAR - 1))
    }

    // Sala 10/12/2026 (v495212): instalada com a tela acesa e a nossa HOME na frente; o Google ficou ~10 s na tela.
    @Test fun instalouComANossaNaFrente_trazJaDentroDaJanela() {
        assertTrue(HomeDesvio.trazerJaDepoisDeInstalar(107_000, 100_000, acesa = true))
        assertTrue(HomeDesvio.trazerJaDepoisDeInstalar(100_000 + HomeDesvio.MARCA_INSTALAR_VALE_MS, 100_000, acesa = true))
    }

    @Test fun instalouSemMarcaApagadaVelhaOuDoFuturo_naoTrazJa() {
        assertFalse(HomeDesvio.trazerJaDepoisDeInstalar(107_000, 0, acesa = true))   // outro app na frente: sem marca
        assertFalse(HomeDesvio.trazerJaDepoisDeInstalar(107_000, 100_000, acesa = false))   // apagada: o receiver já cuida
        assertFalse(HomeDesvio.trazerJaDepoisDeInstalar(100_001 + HomeDesvio.MARCA_INSTALAR_VALE_MS, 100_000, acesa = true))
        assertFalse(HomeDesvio.trazerJaDepoisDeInstalar(5_000, 100_000, acesa = true))   // reboot no meio: relógio recomeçou
    }
}
