package br.paulo.tvlauncher

import android.content.Context
import br.paulo.tvlauncher.privilege.GuardiaoShizuku
import br.paulo.tvlauncher.privilege.PrivilegioDO

/**
 * Liga os ganchos do :core ao que mora no :app (refatoração G, 30/11/2026): shell (GuardiaoShizuku), acessibilidade
 * (AutorizaShizukuService) e Device Owner (PrivilegioDO). Chamado uma vez no LauncherApp.onCreate.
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
        br.paulo.tvlauncher.privilege.JanelaNaFrente.protetorPacote = { ProtetorTela.pacote() }
        br.paulo.tvlauncher.Gatilhos.aoLembretesCasa = { br.paulo.tvlauncher.home.HomeCardsTv.avisarLembretes(it) }
        TvOwner.owner = object : TvOwner.Owner {
            override fun isOwner(ctx: Context) = PrivilegioDO.somosDonos(ctx)
            override fun pinnedVpn(ctx: Context) = PrivilegioDO.vpnFixada(ctx)
            override fun isHidden(ctx: Context, pkg: String) = PrivilegioDO.estaOculto(ctx, pkg)
            override fun hide(ctx: Context, pkg: String, hidden: Boolean) = PrivilegioDO.ocultar(ctx, pkg, hidden)
        }
    }
}
