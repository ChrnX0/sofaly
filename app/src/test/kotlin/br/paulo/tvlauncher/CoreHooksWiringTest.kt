package br.paulo.tvlauncher

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Os ganchos do :core (TvShell, TvAccessibility, TvOwner) só funcionam se o app os ligar na partida do processo. Sem a
 * chamada nada quebra na compilação: o shell, a acessibilidade e o dono sumiriam calados para os módulos de área.
 */
class CoreHooksWiringTest {
    @Test fun appLigaOsGanchos() {
        val app = CodeSource.file("LauncherApp.kt").readText()
        assertTrue("LauncherApp.onCreate chama CoreHooks.connect()", app.contains("CoreHooks.connect()"))
        val hooks = CodeSource.file("CoreHooks.kt").readText()
        val ganchos = listOf("TvShell.runner =", "TvAccessibility.source =", "TvOwner.owner =", "TvScreensaver.screensaver =",
            "Avisos.digitarMudou =", "Gatilhos.aoLembretesCasa =", "Extras.onToggled =",
            // Observador (ObserverStore, no :system): trava, recado grave, onde contar e a batida de cada amostra da rede.
            "ObserverStore.lock =", "ObserverStore.onUrgentNote =", "ObserverStore.onPresent =", "ObserverStore.onNetworkSample =",
            // Congelar sob demanda (foto e período de teste do Observador) e o modo jogo avisando o filtro noturno.
            "ObserverStore.onBeforeFreeze =", "ObserverStore.onStartTrial =", "JogosTv.onGameModeChanged =",
            // O "ligou hoje" do Cuidar de longe e o desempenho no Observador.
            "Gatilhos.onTvOn =", "ObserverStore.onPublish =",
            // Relay: o controle de fora de casa e o que chega de outra casa (continuar, Sessão junto).
            "RelayTv.remoteKey =", "RelayTv.remoteText =", "RelayCasas.onContinue =", "RelayCasas.onTogether =",
            // Efeitos do catálogo da IA que moram no :ui (timer de sono, película, Casa, botão de plugin).
            "TvActions.actions =",
            // Anúncio UPnP e unidade de rede no :system: o painel no ar e o túnel do MCP quando o IP de casa muda.
            "AnuncioUpnp.panelOn =", "AnuncioUpnp.onHomeIpChanged =",
            // Catálogo de falhas no :ui: os sinais de shell e túnel.
            "FalhasTv.appSignals =",
            // Minutos com o shell fora, para o aviso que o painel rápido (no :ui) abre.
            "ShellHealth.minutesDown =",
            // MCP e túnel: relatório do Observador, vigia do acesso e a troca de pacote do Atualizador.
            "ObserverStore.reportJson =", "ShellHealth.report =", "ShellHealth.homeInFront =",
            // O estado da compilação AOT (biblioteca profileinstaller, só no :app) para o Observador.
            "ObserverTv.aotState =",
            "Atualizador.migration =",
            // Configurações no :ui: os empréstimos do shell e do dono e a HOME parada.
            "SettingsHost.host =",
            // Painel web no :ui: a tela ao vivo e o pareamento pelo shell; os cartões dos empréstimos.
            "TvShell.screenStream =", "TvShell.pairing =", "PanelHost.host =",
            // Vigia do acesso e conserto da Sofy no :ui: o re-pareamento automático (AutoPairing).
            "TvShell.autoPair =")
        for (g in ganchos) assertTrue("CoreHooks liga $g", hooks.contains(g))
    }

    @Test fun ganchosMoramNoNucleoSemOApp() {
        for (f in listOf("TvShell.kt", "TvAccessibility.kt", "TvOwner.kt", "TvActions.kt")) {
            val arq = CodeSource.file(f)
            assertTrue("$f mora no :core", arq.path.replace('\\', '/').contains("/core/src/main/"))
            val codigo = arq.readText().lines().map { it.trim() }.filterNot { it.startsWith("*") || it.startsWith("/*") || it.startsWith("//") }
            for (app in listOf("GuardiaoShizuku", "AutorizaShizukuService", "PrivilegioDO"))
                assertTrue("sem $app no código de $f (só nos comentários)", codigo.none { it.contains(app) })
        }
    }

    @Test fun semLigacaoNadaAcontece() {
        // Testes JVM não passam pelo LauncherApp: os ganchos ficam desligados e respondem como uma TV sem nada.
        assertNull(TvAccessibility.service)
        assertFalse(TvAccessibility.on)
    }
}
