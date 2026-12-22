package br.paulo.tvlauncher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import br.paulo.tvlauncher.alarm.AutoDesligar
import br.paulo.tvlauncher.alarm.AutomaticReboot
import br.paulo.tvlauncher.alarm.Despertador
import br.paulo.tvlauncher.backup.BackupAutomatico
import br.paulo.tvlauncher.home.StartupApp
import br.paulo.tvlauncher.mcp.McpServidor
import br.paulo.tvlauncher.mcp.TunelTailscale
import br.paulo.tvlauncher.network.AcordarComLg
import br.paulo.tvlauncher.network.HistoricoRede
import br.paulo.tvlauncher.panel.PainelWeb
import br.paulo.tvlauncher.privilege.DebloatPosOta
import br.paulo.tvlauncher.privilege.Privilegio
import br.paulo.tvlauncher.player.Gravacoes
import br.paulo.tvlauncher.backup.BackupNoturno
import br.paulo.tvlauncher.family.CuidarDeLongeTv
import br.paulo.tvlauncher.alarm.Desligamento
import br.paulo.tvlauncher.alarm.ReturnToSleep
import br.paulo.tvlauncher.observer.ManutencaoNoturna

/**
 * Roda quando a TV termina de REINICIAR: religa a Depuração sem fio (Privilegio.religarDepuracaoSemFio) e abre o app
 * escolhido em "Ao ligar a TV" (StartupApp), se houver.
 * Não dispara quando o Chromecast só acorda do standby: nesse caso o Android não reinicia.
 *
 * ACAO_TESTE existe só para testar por adb sem reiniciar a TV (o shell não pode enviar BOOT_COMPLETED):
 *   adb shell am broadcast -n br.paulo.tvlauncher/.BootReceiver -a br.paulo.tvlauncher.TESTE_BOOT
 */
class BootReceiver : BroadcastReceiver() {
    companion object {
        const val ACAO_TESTE = "br.paulo.tvlauncher.TESTE_BOOT"
        /** Teto da espera pelo 1º quadro da HOME (tela apagada: ela não desenha e o resto liga assim mesmo). */
        const val ESPERA_HOME_MS = 8_000L
        private const val TAG = "TvLauncher.Boot"
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != ACAO_TESTE) return
        Log.i(TAG, "recebido: ${intent.action}")   // prova no log de que o boot chegou (o receiver exige DUMP desde 04/11)
        // A TV tem que acordar no Sofaly (08/12/2026): se o serviço de teclas já ligou com a HOME do Google na frente,
        // traz a nossa; se ainda não ligou, ele mesmo confere ao ligar. E o vigia o religa se o Android não o ligar.
        br.paulo.tvlauncher.home.Home.aoConectarServico(context)
        Privilegio.vigiarServicoTeclas(context, "boot")
        // Gravações agendadas (14/11/2026); se a TV religou no meio de uma, retoma. Lê e grava a lista no disco: no fundo,
        // segurando o broadcast até acabar (caça 03/12/2026).
        val pendenteGravacoes = goAsync()
        val appGravacoes = context.applicationContext
        Fundo.rodar("gravacoes-armar") { try { Gravacoes.armar(appGravacoes) } finally { pendenteGravacoes.finish() } }
        // O resto espera o 1º quadro da nossa HOME (teto ESPERA_HOME_MS). Reboot real da v491381 (08/12/2026): este
        // receiver chegou com a HOME já pedida e montada e ocupou a fila principal 1,5 s antes do 1º quadro dela, com a
        // HOME do Google na tela esse tempo todo. Nada daqui precisa de segundos: alarmes, rotinas e servidores esperam.
        val app = context.applicationContext
        br.paulo.tvlauncher.observer.AfterFirstFrame.run(ESPERA_HOME_MS) { ligarResto(app) }
    }

    private fun ligarResto(context: Context) {
        // Fica na thread da tela: o vigia do shell (GuardiaoShizuku.vigiar) confere e marca sem trava, e chamado de duas
        // threads poderia ligar dois vigias.
        Privilegio.religarDepuracaoSemFio(context)
        Privilegio.vigiarDepuracaoSemFio(context)   // e continua de olho: o Android pode desligá-la logo depois, no boot
        // Shell próprio: reconecta sozinho (espera o Wi-Fi e a depuração sem fio) se faltar algo, e fica vigiando.
        TvShell.watch(context)
        TvShell.ensure(context, "boot")
        // O resto vai para o fundo (11/12/2026). Reboot da v496019 no mudo: com o 1º quadro já desenhado, o
        // AfterFirstFrame roda este bloco direto no receiver, e ele segurou a thread da tela 365 ms (cada alarme e cada
        // servidor é uma chamada ao sistema) bem na hora em que a cruz ganha o rótulo e a leitura do foco pede a 1ª
        // frase. Tudo daqui já é chamado de fora da tela em outros caminhos ou só agenda alarmes.
        val app = context.applicationContext
        Fundo.rodar("boot-resto") { ligarNoFundo(app) }
    }

    private fun ligarNoFundo(context: Context) {
        val teclaAntes = TvIdle.lastKeyAt
        // O próprio Sofaly reiniciou a TV com a tela apagada (conserto): ela volta a dormir (ReturnToSleep.kt).
        val voltarADormir = AutomaticReboot.takeReturnToSleep(context)
        Rotinas.agendar(context)
        runCatching { CuidarDeLongeTv.agendar(context) }   // Cuidar de longe: o próximo lembrete/aviso   // idem para as rotinas por horário (Rotinas.kt)
        Despertador.agendar(context)   // o Android esquece os alarmes agendados quando reinicia
        // ...e o agendar também confere se algum alarme passou da hora com a TV desligada: toca já (até 15 min) ou
        // mostra o aviso "não tocou porque a TV estava desligada" (AlarmeGarantia.conferir).
        Timer.reagendar(context)   // idem para o timer da cozinha (Timer.kt)
        Desligamento.reagendar(context)   // e o timer de sono ("desligar em 60 min"): antes ficava só a contagem na HOME
        LembretesTv.agendar(context)   // lembretes da grade (12/11/2026)
        ManutencaoNoturna.agendar(context)   // idem para a manutenção de madrugada (ManutencaoNoturna.kt)
        McpServidor.ajustar(context); TunelTailscale.ajustar(context)   // MCP pela internet (se ligado)
        PainelWeb.ajustar(context)   // painel no navegador (se ligado): já de pé antes de alguém abrir a HOME
        br.paulo.tvlauncher.relay.RelayTv.ajustar(context)   // relay: escuta os comandos de fora de casa (só com celular pareado)
        BackupAutomatico.talvezGravar(context)   // cópia diária das configurações (ver BackupAutomatico.kt)
        BackupNoturno.agendar(context)   // o Android esquece os alarmes no boot (backup noturno cifrado, se ligado)
        HistoricoRede.iniciar(context)   // histórico de rede: mede desde o boot
        AutoDesligar.iniciar(context)
        AcordarComLg.iniciar(context)
        if (!voltarADormir) StartupApp.aoReiniciar(context)   // "Ao ligar a TV": o app escolhido em Tela e energia (StartupApp.kt)
        DebloatPosOta.talvezReaplicar(context)   // a OTA desfez a limpeza? oculta de novo (DebloatPosOta.kt)
        if (voltarADormir) ReturnToSleep.start(context, teclaAntes)
    }
}
