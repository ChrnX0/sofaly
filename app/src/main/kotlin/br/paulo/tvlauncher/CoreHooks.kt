package br.paulo.tvlauncher

import android.content.Context
import br.paulo.tvlauncher.privilege.GuardiaoShizuku
import br.paulo.tvlauncher.privilege.PrivilegioDO

/**
 * Liga os ganchos do :core ao que mora no :app (refatoração G, 30/11/2026): shell (GuardiaoShizuku), acessibilidade
 * (AutorizaShizukuService), Device Owner (PrivilegioDO) e protetor de tela (ProtetorTela). Chamado uma vez no LauncherApp.onCreate.
 * Roda em todo processo, também no :migration, que não pode ler preferências antes da cópia: quem guarda um gancho
 * não lê prefs nem sobe thread na inicialização da classe.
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
        // Catálogo de falhas (FalhasTv, no :ui): shell, túnel e backup noturno moram no app. Um runCatching por campo,
        // como antes: um sinal que falha não apaga os outros.
        br.paulo.tvlauncher.observer.FalhasTv.appSignals = { c ->
            val saude = br.paulo.tvlauncher.privilege.SaudeAcesso
            br.paulo.tvlauncher.observer.FalhasTv.AppSignals(
                shellOk = runCatching { if (saude.shellEsperado(c)) saude.shellOk() else null }.getOrNull(),
                tunnelNeedsLogin = runCatching { saude.tunelFaltaLogin(c) }.getOrDefault(false),
                backupOn = runCatching { BackupNoturno.ligado(c) }.getOrDefault(false),
                lastBackupOk = runCatching { BackupNoturno.ultimoOkEm(c) }.getOrDefault(0L),
                backupSince = runCatching { BackupNoturno.ligadoDesde(c) }.getOrDefault(0L))
        }
        // Minutos com o shell fora (ShellHealth, no :system) para o aviso que o painel rápido (no :ui) abre.
        br.paulo.tvlauncher.privilege.ShellHealth.minutesDown = { br.paulo.tvlauncher.privilege.SaudeAcesso.minutosForaShell(it) }
        // Anúncio UPnP e unidade de rede (no :system): o painel no ar e o túnel que confere o IP de casa.
        br.paulo.tvlauncher.panel.AnuncioUpnp.panelOn = { br.paulo.tvlauncher.panel.PainelWeb.ligado() }
        br.paulo.tvlauncher.panel.AnuncioUpnp.onHomeIpChanged = { br.paulo.tvlauncher.mcp.TunelTailscale.conferirIp(it) }
        TvScreensaver.screensaver = object : TvScreensaver.Screensaver {
            override fun isOpen() = ProtetorTela.aberto()
            override fun closeIfOpen() = ProtetorTela.fecharSeAberto()
            override fun packageName() = ProtetorTela.pacote()
        }
        // Ligar uma chave dos Extras pela TV (Extras.alternar, no :core): o efeito de cada uma mora no app.
        br.paulo.tvlauncher.settings.Extras.onToggled = { app, c -> br.paulo.tvlauncher.settings.ExtrasTv.efeitos(app, c) }
        br.paulo.tvlauncher.Gatilhos.aoLembretesCasa = { br.paulo.tvlauncher.home.HomeCardsTv.avisarLembretes(it) }
        // O "ligou hoje" do Cuidar de longe (no :ui) para os gatilhos (no :system).
        br.paulo.tvlauncher.Gatilhos.onTvOn = { br.paulo.tvlauncher.CuidarDeLongeTv.tvLigou(it) }
        // Cuidar de longe (no :ui): a foto da tela para o pedido de ajuda vem do controle do painel.
        br.paulo.tvlauncher.CuidarDeLongeTv.screenPhoto = { br.paulo.tvlauncher.panel.PainelControle.foto().first }
        // Loja curada (no :ui) instala pelo mesmo caminho do painel (PainelApps.instalar: dono, shell ou regra da Play).
        br.paulo.tvlauncher.player.LojaCurada.install = { c, entrada, tamanho ->
            br.paulo.tvlauncher.PainelApps.instalar(c, entrada, tamanho).let { br.paulo.tvlauncher.player.LojaCurada.Installed(it.versao, it.motivo) }
        }
        // Relay (no :system): o controle remoto de fora de casa e o que chega de outra casa moram no app.
        br.paulo.tvlauncher.relay.RelayTv.remoteKey = { c, nome -> br.paulo.tvlauncher.panel.PainelControle.tecla(c, nome) }
        br.paulo.tvlauncher.relay.RelayTv.remoteText = { c, texto -> br.paulo.tvlauncher.panel.PainelControle.digitar(c, texto) }
        br.paulo.tvlauncher.relay.RelayCasas.onContinue = { c, corpo, de -> br.paulo.tvlauncher.ContinuarOutraTv.receber(c, corpo, de) }
        br.paulo.tvlauncher.relay.RelayCasas.onTogether = { c, de, caminho, corpo -> br.paulo.tvlauncher.SessaoJunto.doRelay(c, de, caminho, corpo) }
        // MCP e túnel: o relatório do Observador e o vigia do acesso moram no app.
        br.paulo.tvlauncher.observer.ObserverStore.reportJson = { c, linhas -> br.paulo.tvlauncher.observer.ObserverTv.reportJson(c, linhas) }
        br.paulo.tvlauncher.privilege.ShellHealth.report = { br.paulo.tvlauncher.privilege.SaudeAcesso.json(it) }
        br.paulo.tvlauncher.privilege.ShellHealth.homeInFront = { br.paulo.tvlauncher.privilege.SaudeAcesso.naHome(it) }
        // Troca de pacote (PackageMigration) para o Atualizador.
        Atualizador.migration = object : Atualizador.Migration {
            override fun allowed(ctx: Context, alone: Boolean) = PackageMigration.allowed(ctx, sozinho = alone)
            override fun start(ctx: Context) = PackageMigration.start(ctx)
            override fun installNewApk(ctx: Context, apk: java.io.File, sender: android.content.IntentSender) =
                PackageMigration.installNewApk(ctx, apk, sender)
        }
        // Pelo shell próprio (GuardiaoShizuku e libadb, no :app): a tela ao vivo do painel e o pareamento pela TV.
        TvShell.screenStream = { c, saida, parar -> br.paulo.tvlauncher.player.VideoAoVivo.transmitir(c, saida, parar) }
        TvShell.pairing = { br.paulo.tvlauncher.privilege.PareamentoNaTv.comecar(it) }
        // Painel web (no :ui): os cartões do shell e do dono emprestados (bibliotecas do Shizuku e do Dhizuku).
        br.paulo.tvlauncher.panel.PanelHost.host = object : br.paulo.tvlauncher.panel.PanelHost.Host {
            override fun shellLending(ctx: Context) = PainelShizuku.estado(ctx)
            override fun setShellLending(ctx: Context, pkg: String, allow: Boolean) = PainelShizuku.mudar(ctx, pkg, allow)
            override fun ownerLending(ctx: Context) = PainelDono.estado(ctx)
            override fun setOwnerLending(ctx: Context, pkg: String, action: String) = PainelDono.mudar(ctx, pkg, action)
        }
        // Configurações (no :ui): painel web, shell e dono emprestados, HOME parada e mudar de TV.
        br.paulo.tvlauncher.settings.SettingsHost.host = object : br.paulo.tvlauncher.settings.SettingsHost.Host {
            override fun panelOn() = br.paulo.tvlauncher.panel.PainelWeb.ligado()
            override fun applyPanel(ctx: Context) = br.paulo.tvlauncher.panel.PainelWeb.ajustar(ctx)
            override fun restartPanel(ctx: Context) = br.paulo.tvlauncher.panel.PainelWeb.recomecar(ctx)
            override fun panelPinChanged(ctx: Context) = br.paulo.tvlauncher.panel.PainelWeb.pinTrocado(ctx)
            override fun networkDriveChanged(ctx: Context) = br.paulo.tvlauncher.panel.PainelWeb.unidadeRedeMudou(ctx)
            override fun networkDriveAddress(ctx: Context) = br.paulo.tvlauncher.panel.PainelWeb.enderecoUnidade(ctx)
            override fun shellLendingMode(ctx: Context) = br.paulo.tvlauncher.privilege.ShizukuEmbutido.modo(ctx)
            override fun setShellLendingMode(ctx: Context, mode: br.paulo.tvlauncher.privilege.RegrasEmprestimo.Modo) =
                br.paulo.tvlauncher.privilege.ShizukuEmbutido.definirModo(ctx, mode)
            override fun shellLendingStopped(ctx: Context) = br.paulo.tvlauncher.privilege.ShizukuEmbutido.parado(ctx)
            override fun ownerLendingOn(ctx: Context) = br.paulo.tvlauncher.privilege.DonoEmprestado.ligado(ctx)
            override fun setOwnerLending(ctx: Context, on: Boolean) = br.paulo.tvlauncher.privilege.DonoEmprestado.definirLigado(ctx, on)
            override fun ownerLendingStopped(ctx: Context) = br.paulo.tvlauncher.privilege.DonoEmprestado.parado(ctx)
            override fun homeDims(ctx: Context) = br.paulo.tvlauncher.home.HomeDimmer.on(ctx)
            override fun setHomeDims(ctx: Context, dim: Boolean) = br.paulo.tvlauncher.home.HomeDimmer.set(ctx, dim)
            override fun appsMissingFromMove(ctx: Context) = br.paulo.tvlauncher.backup.MudarDeTv.faltam(ctx)
        }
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
            override fun applyHomeVpn(ctx: Context) = PrivilegioDO.aplicarVpnDaCasa(ctx)
        }
        // Efeitos do catálogo da IA que moram no :ui (TvActions, no :core): o pedido da IA não precisa enxergá-los.
        TvActions.actions = object : TvActions.Actions {
            override fun sleepTimer(ctx: Context, minutes: Int): String? {
                if (minutes == 0) Desligamento.cancelar(ctx) else Desligamento.agendar(ctx, minutes)
                return null
            }
            override fun nightFilter(ctx: Context, on: Boolean) = br.paulo.tvlauncher.settings.FiltroNoturno.forcar(ctx, on)
            override fun homeReady(ctx: Context) = br.paulo.tvlauncher.network.CasaHA.configurado(ctx)
            override fun homeAction(ctx: Context, entity: String, action: String) =
                br.paulo.tvlauncher.network.CasaHA.acionar(ctx, entity, action)
            // Só o que o dono ligou (OK + certificado) e com o plano que permite plugins; o clique roda fora da tela.
            override fun pluginButton(ctx: Context, pkg: String): Boolean {
                val p = PluginTilesTv.instalados(ctx).firstOrNull { it.pacote == pkg }
                if (p == null || !PluginTilesTv.permitido(ctx, p.pacote) ||
                    !br.paulo.tvlauncher.settings.Planos.permite(ctx, br.paulo.tvlauncher.settings.Planos.Recurso.PLUGINS)) return false
                Fundo.rodar("plugin-button") { PluginTilesTv.clicar(ctx, p) }
                return true
            }
        }
    }
}
