package br.paulo.tvlauncher

import android.content.Context
import br.paulo.tvlauncher.privilege.GuardiaoShizuku
import br.paulo.tvlauncher.privilege.PrivilegioDO

/**
 * Liga os ganchos do :core ao que mora no :app (refatoração G, 30/11/2026): shell (GuardiaoShizuku), acessibilidade
 * (AutorizaShizukuService), Device Owner (PrivilegioDO) e protetor de tela (ProtetorTela). Chamado uma vez no LauncherApp.onCreate.
 */
object CoreHooks {
    fun connect() {
        TvShell.runner = object : TvShell.Runner {
            override fun run(ctx: Context, cmd: String, timeoutMs: Long) = GuardiaoShizuku.comando(ctx, cmd, timeoutMs)
            override fun ensure(ctx: Context, reason: String, evenIfFine: Boolean) = GuardiaoShizuku.garantir(ctx, reason, evenIfFine)
            override fun checkAndHeal(ctx: Context, timeoutMs: Long) = GuardiaoShizuku.verificarECurar(ctx, timeoutMs)
        }
        TvAccessibility.source = { AutorizaShizukuService.instancia }
        Avisos.digitarMudou = {
            AutorizaShizukuService.instancia?.let { s ->
                android.os.Handler(android.os.Looper.getMainLooper()).post { br.paulo.tvlauncher.input.TecladoCelular.ajustar(s) }
            }
        }
        // Um monitor só para o registro e os recados da Sofy (ObserverStore no :system, o juiz no ObserverTv).
        br.paulo.tvlauncher.observer.ObserverStore.lock = br.paulo.tvlauncher.observer.ObserverTv
        br.paulo.tvlauncher.observer.ObserverStore.onUrgentNote = { br.paulo.tvlauncher.observer.SofyTv.phone(it) }
        br.paulo.tvlauncher.observer.ObserverStore.onPresent = { br.paulo.tvlauncher.observer.SofyTv.present(it) }
        // Congelar um app "abre só quando chamado" (OnDemandTv, no :system): a foto antes e o período de teste do Observador.
        br.paulo.tvlauncher.observer.ObserverStore.onBeforeFreeze = { br.paulo.tvlauncher.observer.ObserverTv.beforeFreeze(it) }
        br.paulo.tvlauncher.observer.ObserverStore.onStartTrial = { c, pkg, antes -> br.paulo.tvlauncher.observer.ObserverTv.startTrial(c, pkg, antes) }
        // Modo jogo mudou (JogosTv, no :system): o filtro noturno (no :ui) espera ou volta.
        br.paulo.tvlauncher.games.JogosTv.onGameModeChanged = { br.paulo.tvlauncher.settings.FiltroNoturno.avaliar() }
        // A batida do Observador é cada amostra do histórico da rede (HistoricoRede, no :system).
        br.paulo.tvlauncher.observer.ObserverStore.onNetworkSample =
            { c, internet, latMs, dbm -> br.paulo.tvlauncher.observer.ObserverTv.fromNetworkSample(c, internet, latMs, dbm) }
        TvScreensaver.screensaver = object : TvScreensaver.Screensaver {
            override fun isOpen() = ProtetorTela.aberto()
            override fun closeIfOpen() = ProtetorTela.fecharSeAberto()
            override fun packageName() = ProtetorTela.pacote()
        }
        // Ligar uma chave dos Extras pela TV (Extras.alternar, no :core): o efeito de cada uma mora no app.
        br.paulo.tvlauncher.settings.Extras.onToggled = { app, c -> br.paulo.tvlauncher.settings.ExtrasTv.efeitos(app, c) }
        br.paulo.tvlauncher.Gatilhos.aoLembretesCasa = { br.paulo.tvlauncher.home.HomeCardsTv.avisarLembretes(it) }
        // Cenas (no :app) para os gatilhos e as rotinas (no :system); o "ligou hoje" do Cuidar de longe mora no app.
        br.paulo.tvlauncher.network.SceneRunner.run = { c, nome, origem -> br.paulo.tvlauncher.network.Cenas.rodar(c, nome, origem) }
        br.paulo.tvlauncher.Gatilhos.onTvOn = { br.paulo.tvlauncher.CuidarDeLongeTv.tvLigou(it) }
        // Cuidar de longe (no :ui): a foto da tela para o pedido de ajuda vem do controle do painel.
        br.paulo.tvlauncher.CuidarDeLongeTv.screenPhoto = { br.paulo.tvlauncher.panel.PainelControle.foto().first }
        // Registro de casos da Sofy (no :system): caso novo vira foto da rede de Sofys (SofyFleetTv, no :app).
        br.paulo.tvlauncher.observer.SofyRepairTv.onNewCase = { c, chave -> br.paulo.tvlauncher.observer.SofyFleetTv.snapshot(c, chave) }
        // Loja curada (no :ui) instala pelo mesmo caminho do painel (PainelApps.instalar: dono, shell ou regra da Play).
        br.paulo.tvlauncher.player.LojaCurada.install = { c, entrada, tamanho ->
            br.paulo.tvlauncher.PainelApps.instalar(c, entrada, tamanho).let { br.paulo.tvlauncher.player.LojaCurada.Installed(it.versao, it.motivo) }
        }
        // Relay (no :system): o controle remoto de fora de casa e o que chega de outra casa moram no app.
        br.paulo.tvlauncher.relay.RelayTv.remoteKey = { c, nome -> br.paulo.tvlauncher.panel.PainelControle.tecla(c, nome) }
        br.paulo.tvlauncher.relay.RelayTv.remoteText = { c, texto -> br.paulo.tvlauncher.panel.PainelControle.digitar(c, texto) }
        br.paulo.tvlauncher.relay.RelayCasas.onContinue = { c, corpo, de -> br.paulo.tvlauncher.ContinuarOutraTv.receber(c, corpo, de) }
        br.paulo.tvlauncher.relay.RelayCasas.onTogether = { c, de, caminho, corpo -> br.paulo.tvlauncher.SessaoJunto.doRelay(c, de, caminho, corpo) }
        // Desempenho (no :system) publica no Observador (ObserverTv.publish: caixa-preta e a batida da Sofy).
        br.paulo.tvlauncher.observer.ObserverStore.onPublish = { sinal, valor -> br.paulo.tvlauncher.observer.ObserverTv.publish(sinal, valor) }
        TvOwner.owner = object : TvOwner.Owner {
            override fun isOwner(ctx: Context) = PrivilegioDO.somosDonos(ctx)
            override fun pinnedVpn(ctx: Context) = PrivilegioDO.vpnFixada(ctx)
            override fun isHidden(ctx: Context, pkg: String) = PrivilegioDO.estaOculto(ctx, pkg)
            override fun hide(ctx: Context, pkg: String, hidden: Boolean) = PrivilegioDO.ocultar(ctx, pkg, hidden)
            override fun grant(ctx: Context, pkg: String, permission: String) = PrivilegioDO.conceder(ctx, pkg, permission)
            override fun permissionState(ctx: Context, pkg: String, permission: String) = PrivilegioDO.estadoPermissao(ctx, pkg, permission)
            override fun setPermission(ctx: Context, pkg: String, permission: String, state: Int) =
                PrivilegioDO.definirPermissao(ctx, pkg, permission, state)
            override fun applyPolicies(ctx: Context) = PrivilegioDO.aplicar(ctx)
            override fun reinforceVpn(ctx: Context) = PrivilegioDO.reforcarVpn(ctx)
        }
    }
}
