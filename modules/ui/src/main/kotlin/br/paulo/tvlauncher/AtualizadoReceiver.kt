package br.paulo.tvlauncher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import br.paulo.tvlauncher.home.Home
import br.paulo.tvlauncher.home.HomeDesvio
import br.paulo.tvlauncher.mcp.McpServidor
import br.paulo.tvlauncher.mcp.TunelTailscale
import br.paulo.tvlauncher.panel.PainelWeb
import br.paulo.tvlauncher.privilege.Privilegio
import br.paulo.tvlauncher.relay.RelayTv

/**
 * Logo depois de uma versão nova do launcher ser instalada (MY_PACKAGE_REPLACED, 14/11/2026).
 *
 * A instalação mata o processo E a tarefa da nossa MainActivity ("stop br.paulo.tvlauncher due to installPackageLI"),
 * e quem fica no topo da pilha da HOME é a do launcherx.
 *  - Tela apagada (a atualização sozinha é de madrugada): a nossa volta para o topo já na instalação; a TV acorda nela.
 *  - Tela acesa (v457540, 14/11 14:44, instalada logo depois de sair do protetor): a do Google subiu na frente com o
 *    nosso processo morto. O vigia da acessibilidade (Home.janelaApareceu) não viu a janela aparecer, porque o serviço
 *    só religa uns segundos depois, e a TV ficou na tela do Google. Agora, assim que o serviço religa, conferimos quem
 *    está na frente: se for o launcherx, trazemos a nossa; se for outro app (alguém assistindo), não mexemos.
 *  - 08/12/2026 (v491001 na Sala, tela apagada): depois de instalar, as teclas do controle e o MCP não voltaram. O MCP,
 *    o túnel e o painel só subiam pelo boot ou pelo serviço de teclas; agora sobem aqui também, e o vigia do serviço
 *    (Privilegio.vigiarServicoTeclas) o religa se o Android o deixou na lista mas desligado. Mora em :ui (era :system)
 *    para alcançar o McpServidor e o PainelWeb; o nome da classe no manifesto não mudou.
 *  - 10/12/2026 (v495212 na Sala, tela acesa): o Google ficou ~10 s na tela; a nossa só voltou ~3,5 s depois de o
 *    processo subir, esperando a acessibilidade. Se a instalação saiu com a nossa HOME na frente (Home.anotarAntesDeInstalar),
 *    pede a nossa na hora (Home.trazerDepoisDeInstalar); sem a marca, segue a conferência de antes.
 */
class AtualizadoReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val app = ctx.applicationContext
        // O acesso de fora (MCP, túnel, painel, relay) volta como no boot, sem depender do serviço de teclas religar.
        McpServidor.ajustar(app); TunelTailscale.ajustar(app)
        PainelWeb.ajustar(app)
        RelayTv.ajustar(app)
        Privilegio.religarAcessibilidade(app)
        Privilegio.vigiarServicoTeclas(app, "depois de instalar")
        // Se o serviço religar depois das conferências daqui (~8 s), ele mesmo confere a frente (Home.aoConectarServico).
        Home.conferirAoConectarAte = SystemClock.elapsedRealtime() + HomeDesvio.JANELA_BOOT_MS
        if (!Home.segurarHome(ctx)) return   // sem o launcherx a HOME do sistema já é a nossa; devolvida, é a do Google
        val acesa = app.getSystemService(PowerManager::class.java)?.isInteractive ?: true
        Log.i(TAG, "versão nova instalada (tela ${if (acesa) "acesa: confere quem está na frente" else "apagada: nossa HOME de volta ao topo"})")
        if (!acesa) { Home.irParaHome(app); return }
        // A instalação saiu com a nossa HOME na frente (marca do Atualizador): pede já, sem os ~3,5 s de esperar o serviço.
        if (Home.trazerDepoisDeInstalar(app, acesa)) return
        val fim = goAsync()   // segura o receiver enquanto a acessibilidade religa (bem menos que os 10 s do limite)
        conferir(app, 0) { fim.finish() }
    }

    private fun conferir(ctx: Context, tentativa: Int, pronto: () -> Unit) {
        val servico = TvAccessibility.service
        val naFrente = servico?.let { s -> try { s.rootInActiveWindow?.packageName?.toString() } catch (_: Exception) { null } }
        when (HomeDesvio.depoisDeAtualizar(servico != null, naFrente, tentativa)) {
            HomeDesvio.AposAtualizar.TROCAR -> {
                Log.i(TAG, "depois da instalação a HOME do launcherx ficou na frente: trazendo a nossa")
                Home.irParaHome(ctx); pronto()
            }
            HomeDesvio.AposAtualizar.ESPERAR -> principal.postDelayed({ conferir(ctx, tentativa + 1, pronto) }, HomeDesvio.ESPERA_CONFERIR_MS)
            HomeDesvio.AposAtualizar.DEIXAR -> { Log.i(TAG, "depois da instalação: na frente está ${naFrente ?: "?"}, não mexe"); pronto() }
        }
    }

    companion object {
        private const val TAG = "TvLauncher.Home"
        private val principal = Handler(Looper.getMainLooper())
    }
}
