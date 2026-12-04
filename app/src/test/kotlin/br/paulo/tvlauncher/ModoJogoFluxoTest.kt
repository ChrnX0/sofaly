package br.paulo.tvlauncher

import br.paulo.tvlauncher.games.Jogos
import br.paulo.tvlauncher.games.JogosTv
import br.paulo.tvlauncher.privilege.JanelaNaFrente
import br.paulo.tvlauncher.settings.Extras
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * Modo jogo (checklist 268): um jogo na frente + chave ligada = protetor, filtro noturno e avisos não interrompem.
 * Usa o mesmo sinal do serviço de acessibilidade (JanelaNaFrente) e a escolha "é jogo" do JogosTv. O que não foi
 * verificado: o evento vindo do serviço de acessibilidade real e o filtro noturno de fato voltando na TV.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class ModoJogoFluxoTest {
    private val ctx get() = RuntimeEnvironment.getApplication()
    private val jogo = "com.exemplo.jogo.teste268"
    private val video = "com.exemplo.video.teste268"
    private var mudancas = 0
    private var hookAntes: () -> Unit = {}

    @Before fun prepara() {
        hookAntes = JogosTv.onGameModeChanged
        mudancas = 0
        JogosTv.onGameModeChanged = { mudancas++ }
        Extras.definir(ctx, Extras.Chave.MODO_JOGO, true)
        JogosTv.escolher(ctx, jogo, Jogos.Grupo.TV.name)    // o jogador marcou: este app é jogo
        JogosTv.escolher(ctx, video, Jogos.FORA)            // este não é, mesmo que declare ser
        JanelaNaFrente.apareceu("com.outro.app")
        JogosTv.janela(ctx)
        mudancas = 0
    }

    @After fun limpa() { JogosTv.onGameModeChanged = hookAntes; Extras.definir(ctx, Extras.Chave.MODO_JOGO, true) }

    @Test fun jogoNaFrenteComChaveLigadaLigaOModo() {
        JanelaNaFrente.apareceu(jogo)
        assertTrue(JogosTv.modoJogoAgora(ctx))
    }

    @Test fun chaveDesligadaOuAppQueNaoEJogoNaoLiga() {
        JanelaNaFrente.apareceu(jogo)
        Extras.definir(ctx, Extras.Chave.MODO_JOGO, false)
        assertFalse("chave desligada", JogosTv.modoJogoAgora(ctx))
        Extras.definir(ctx, Extras.Chave.MODO_JOGO, true)
        JanelaNaFrente.apareceu(video)
        assertFalse("app marcado como fora", JogosTv.modoJogoAgora(ctx))
        JanelaNaFrente.apareceu(ctx.packageName)
        assertFalse("o próprio launcher não conta", JogosTv.modoJogoAgora(ctx))
    }

    @Test fun dialogoDoSistemaPorCimaNaoTiraONemPoeOModo() {
        JanelaNaFrente.apareceu(jogo)
        JanelaNaFrente.apareceu("com.android.systemui")
        JanelaNaFrente.apareceu("android")
        assertTrue(JogosTv.modoJogoAgora(ctx))
    }

    @Test fun filtroNoturnoSoEhAvisadoNasTrocas() {
        JogosTv.janela(ctx); assertEquals("nada mudou", 0, mudancas)
        JanelaNaFrente.apareceu(jogo); JogosTv.janela(ctx); assertEquals("entrou no jogo", 1, mudancas)
        JogosTv.janela(ctx); JogosTv.janela(ctx); assertEquals("continua no jogo", 1, mudancas)
        JanelaNaFrente.apareceu(video); JogosTv.janela(ctx); assertEquals("saiu do jogo", 2, mudancas)
    }
}
