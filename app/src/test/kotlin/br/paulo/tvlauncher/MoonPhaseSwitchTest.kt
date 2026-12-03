package br.paulo.tvlauncher

import br.paulo.tvlauncher.settings.Extras
import br.paulo.tvlauncher.weather.ClimaFontes
import br.paulo.tvlauncher.weather.IconesClima
import br.paulo.tvlauncher.weather.Lua
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * Chave "Fase da lua" (Extras.CARTAO_LUA, caça 03/12/2026): desligada, a noite limpa volta à lua crescente comum em
 * toda tela (home, painel rápido, Previsão, relógio escuro, protetor), não só no cartão da lua e na faixa do protetor.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class MoonPhaseSwitchTest {
    private val ctx get() = RuntimeEnvironment.getApplication()
    private val agora = 1_795_000_000_000L
    private val crescente = IconesClima.chave(0, dia = false)

    @Before fun prepara() { AppContext.app = ctx }
    @After fun limpa() { Extras.prefs(ctx).edit().clear().commit() }

    @Test fun ligadaPorPadraoMostraAFaseDeHoje() {
        assertEquals(Lua.chaveIcone(agora, -23.5), IconesClima.comFaseDaLua(crescente, -23.5, agora))
    }

    @Test fun desligadaOIconeDaNoiteFicaACrescente() {
        Extras.definir(ctx, Extras.Chave.CARTAO_LUA, false)
        assertEquals(crescente, IconesClima.comFaseDaLua(crescente, -23.5, agora))
    }

    @Test fun desligadaAHomeTambemFicaNaCrescente() {
        Extras.definir(ctx, Extras.Chave.CARTAO_LUA, false)
        assertEquals(crescente, ClimaFontes.iconeDoClima(0, eDia = false, chovendo = false, lat = -23.5))
    }

    @Test fun ligadaAHomeMostraAFase() {
        Extras.definir(ctx, Extras.Chave.CARTAO_LUA, true)
        assertEquals(Lua.chaveIcone(System.currentTimeMillis(), -23.5),
            ClimaFontes.iconeDoClima(0, eDia = false, chovendo = false, lat = -23.5))
    }
}
