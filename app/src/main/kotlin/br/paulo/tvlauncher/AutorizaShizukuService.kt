package br.paulo.tvlauncher

import android.accessibilityservice.AccessibilityService
import android.util.Log
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import br.paulo.tvlauncher.alarm.AutoDesligar
import br.paulo.tvlauncher.alarm.HoraDormirTv
import br.paulo.tvlauncher.alarm.NaoPerturbeTv
import br.paulo.tvlauncher.family.TempoTelaTv
import br.paulo.tvlauncher.games.JogosTv
import br.paulo.tvlauncher.home.Home
import br.paulo.tvlauncher.input.BotoesControle
import br.paulo.tvlauncher.input.SomNavegacaoTv
import br.paulo.tvlauncher.input.TecladoCelular
import br.paulo.tvlauncher.input.TesteTeclas
import br.paulo.tvlauncher.mcp.McpServidor
import br.paulo.tvlauncher.mcp.TunelTailscale
import br.paulo.tvlauncher.network.AcordarComLg
import br.paulo.tvlauncher.network.CasaHA
import br.paulo.tvlauncher.network.iniciar
import br.paulo.tvlauncher.network.HistoricoRede
import br.paulo.tvlauncher.network.UnifiCliente
import br.paulo.tvlauncher.panel.PainelWeb
import br.paulo.tvlauncher.player.OnDemandTv
import br.paulo.tvlauncher.privilege.JanelaNaFrente
import br.paulo.tvlauncher.privilege.PrivilegioDO
import br.paulo.tvlauncher.privilege.SaudeAcesso
import br.paulo.tvlauncher.privilege.ShizukuEmbutido
import br.paulo.tvlauncher.settings.FiltroNoturno
import br.paulo.tvlauncher.weather.AvisoChuva
import br.paulo.tvlauncher.family.CuidarDeLongeTv
import br.paulo.tvlauncher.observer.ManutencaoNoturna

/**
 * Serviço de acessibilidade do launcher. Hoje só trata teclas do controle remoto (ver [onKeyEvent]) — chegou a
 * aprovar sozinho os diálogos de permissão do Shizuku, mas esse app foi desinstalado em 03/11 (o launcher migrou
 * para o Device Owner para a maior parte do que precisava, ver [PrivilegioDO]) e esse código foi removido.
 */
class AutorizaShizukuService : AccessibilityService() {
    companion object {
        /** O serviço ligado, para quem precisa de uma janela de acessibilidade (ver PareamentoNaTv). null = desligado. */
        @Volatile var instancia: AutorizaShizukuService? = null
        /**
         * Teto da espera pelo 1º quadro da HOME antes de ligar painel, MCP e vigias (tela apagada: a HOME não desenha).
         * Era 3 s; no reboot real da v491381 o 1º quadro saiu 6,3 s depois do pedido e o resto (214 ms) rodou antes dele.
         */
        const val ESPERA_HOME_MS = 8_000L
    }

    override fun onServiceConnected() {
        super.onServiceConnected(); instancia = this
        br.paulo.tvlauncher.observer.StartupTrace.marcar("a11y_inicio")   // abertura a frio: o serviço religa no mesmo fio da HOME
        // Boot ou depois de instalar: a HOME do Google abriu antes de nós (08/12/2026). Primeiro de tudo: a nossa HOME só
        // nasce quando esta fila esvazia, então o resto (1,2 s no boot da Sala) espera o 1º quadro dela, até ESPERA_HOME_MS.
        // Abertura a frio com a nossa HOME já pedida (08/12/2026, medida A/B da G): ligarResto rodava aqui, ~100 ms na fila
        // principal, às vezes antes do 1º quadro da HOME. Agora espera o quadro nos dois caminhos; HOME já desenhada = roda na hora.
        if (Home.aoConectarServico(this)) br.paulo.tvlauncher.observer.StartupTrace.marcar("a11y_home_pedida")
        // Leitor de foco ligado: o motor de voz abre já (só liga ao serviço do TTS; a voz carrega no processo dele), para
        // a 1ª fala da HOME não esperar a voz carregar. Depois de pedir a HOME, para não atrasá-la.
        br.paulo.tvlauncher.input.VozFoco.aoConectarServico(this)
        br.paulo.tvlauncher.observer.AfterFirstFrame.run(ESPERA_HOME_MS) { if (instancia === this) ligarResto() }
    }

    /** O que o serviço liga ao conectar, menos a HOME (ver onServiceConnected). */
    private fun ligarResto() {
        // O sistema religa este serviço sempre que o processo do launcher sobe de novo (reinício, restauração de
        // backup, falta de memória), mesmo sem a HOME na frente. Então é daqui que o painel no navegador volta.
        // Servidores e vigias que só falam com o sistema vão para o fundo (11/12/2026): no reboot este bloco roda junto
        // com o rótulo da cruz e a 1ª fala da leitura do foco. São os mesmos que o BootReceiver e a HOME já chamam de fora
        // da tela (@Synchronized ou idempotentes por conta própria).
        val app = applicationContext
        Fundo.rodar("a11y-servicos") {
            PainelWeb.ajustar(app)
            McpServidor.ajustar(app); TunelTailscale.ajustar(app)   // MCP pela internet (se ligado)
            HistoricoRede.iniciar(app)   // histórico de rede (para o painel) e o "desligar sozinha": também voltam daqui
            AutoDesligar.iniciar(app)
            AcordarComLg.iniciar(app)   // LG ligada pelo controle dela acorda o Chromecast: volta também quando o processo renasce com a tela apagada
            ManutencaoNoturna.agendar(app)   // o alarme da manutenção de madrugada (o vigia fica abaixo, na tela)
        }
        AvisoTv.retomar(app)   // recado guardado com a tela apagada: continua esperando depois de o processo renascer
        AvisoChuva.vigiar(this)   // aviso de chuva por cima de qualquer tela (a cada 30 min, só com a tela acesa)
        UnifiCliente.vigiar(this) // aparelho novo no roteador UniFi (a cada 5 min, só com o aviso ligado no painel)
        FiltroNoturno.iniciar(this)   // película âmbar à noite (só com a chave ligada em Extras)
        br.paulo.tvlauncher.family.KidsBreakTv.aoConectar(this)   // pausa no modo infantil: o relógio volta com o processo (e semeia a frente)
        HoraDormirTv.aoConectar(this)   // hora de dormir: o relógio de quem já está assistindo volta com o processo
        TempoTelaTv.aoConectar(this)   // tempo de tela por dia: também volta com o processo, sem esperar janela nova (caça 02/12/2026)
        SaudeAcesso.vigiar(this)   // aviso "acesso remoto parado" (shell próprio / túnel), ver SaudeAcesso.kt
        ManutencaoNoturna.vigiar(this)   // manutenção de madrugada + resumo de manhã (o alarme foi agendado no fundo, acima)
        CuidarDeLongeTv.iniciar(this)   // Cuidar de longe: lê a tecla de ajuda e agenda o próximo lembrete/aviso
        Gatilhos.iniciar(this)   // eventos como gatilho de cena (ideia 7): tela acesa e sessões de mídia
        br.paulo.tvlauncher.home.StartupApp.iniciar(this)   // "Ao ligar a TV": abre o app escolhido ao acordar do standby
        TecladoCelular.ajustar(this)   // ideia 57: foco de campo de texto só com o aviso ligado
        JogosTv.iniciarControles(this)   // card Jogos: ligar um controle abre a tela Jogos (só com a chave ligada)
        CasaHA.iniciar(this)   // Home Assistant: publica o estado da TV e vigia a campainha (só se configurado)
        br.paulo.tvlauncher.observer.StartupTrace.marcar("a11y_fim")
    }
    override fun onUnbind(intent: android.content.Intent?): Boolean { instancia = null; FiltroNoturno.parar(); JogosTv.pararControles(); return super.onUnbind(intent) }
    override fun onDestroy() { instancia = null; super.onDestroy() }

    // Só TYPE_WINDOW_STATE_CHANGED (ver autoriza_acessibilidade.xml): poucas por minuto, quando uma tela abre.
    override fun onAccessibilityEvent(evento: AccessibilityEvent?) {
        if (evento?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            Home.janelaApareceu(this, evento.packageName, evento.className)
            JanelaNaFrente.apareceu(evento.packageName, evento.className)   // quem está na frente (MCP, rotinas, Casa, saúde do acesso)
            br.paulo.tvlauncher.family.KidsBreakTv.frente(this, evento.packageName, evento.className)   // a frente das regras da família (sem teclado e diálogos), antes delas
            ShizukuEmbutido.janelaApareceu(this, evento.packageName)   // shell emprestado sob demanda: cliente na frente sobe o servidor
            SomNavegacaoTv.pacoteNaFrente = evento.packageName?.toString()
            OnDemandTv.onWindow(this, evento.packageName)   // sob demanda: saiu da frente -> congela de novo depois de 2 min
            br.paulo.tvlauncher.observer.GoogleHomeTrimTv.onWindow(evento.packageName)   // launcher do Google: quando foi usado
            SaudeAcesso.janela(this, evento.packageName, evento.className)   // HOME na frente: hora boa para aviso pendente
            br.paulo.tvlauncher.home.TravaCartaoTv.janela(this, evento.packageName, evento.className)   // app travado por PIN aberto por outro caminho
            HoraDormirTv.janela(this, evento.packageName, evento.className)   // hora de dormir: app fora da lista volta para a HOME
            TempoTelaTv.janela(this)   // tempo de tela por dia (ideia 33): conta e fecha se acabou
            br.paulo.tvlauncher.family.KidsBreakTv.janela(this)   // pausa no modo infantil: na pausa, app volta para a HOME
            JogosTv.janela(this)   // modo jogo: entrou ou saiu de um jogo -> o filtro noturno se reavalia
            NaoPerturbeTv.janela(this)   // elevação 11.4: o filme acabou -> o resumo dos avisos que esperaram
            VigiaTrailer.janela(this, evento.packageName, evento.className)   // trailer no YouTube: saiu dele por outro caminho -> fecha o YouTube
        } else if (evento?.eventType == AccessibilityEvent.TYPE_VIEW_FOCUSED) {
            if (!br.paulo.tvlauncher.privilege.AutoPairing.running) TecladoCelular.foco(this, evento)   // ideia 57: só chega com o aviso "Digitar na TV" ligado (TecladoCelular.ajustar)
        }
    }

    /**
     * Teclas do controle: o serviço de acessibilidade vê cada tecla ANTES do app da frente e antes dos botões
     * "globais" (Netflix, YouTube), que o sistema manda direto para outro app sem passar pelo launcher.
     * Os botões Netflix e YouTube vão para BotoesControle (true = o sistema não os vê); o resto segue normal (false).
     * Para descobrir o código de um botão novo: adb logcat -s TvLauncher.Tecla (registra só em modo depuração do log, nível D).
     */
    override fun onKeyEvent(e: KeyEvent): Boolean = tecla(e)

    /** O funil das teclas. Também recebe a tecla falsa do adb (EXTRAS "tecla", ver TeclaFalsa), sempre na thread principal. */
    fun tecla(e: KeyEvent): Boolean {
        // Só registra com o log da tag ligado (adb shell setprop log.tag.TvLauncher.Tecla DEBUG). Antes saía sempre:
        // com um teclado Bluetooth, o que se digitava (senhas inclusive) ia parar no logcat (revisão de 04/11/2026).
        if (Log.isLoggable("TvLauncher.Tecla", Log.DEBUG))
            Log.d("TvLauncher.Tecla", "tecla=${KeyEvent.keyCodeToString(e.keyCode)} (${e.keyCode}) scan=${e.scanCode} " +
                "acao=${if (e.action == KeyEvent.ACTION_DOWN) "desce" else "sobe"} repete=${e.repeatCount}")
        TesteTeclas.registrar(e)   // testador de teclas: só grava se armado (máx. 2 min, só na memória)
        br.paulo.tvlauncher.companion.FindRemote.touched(this, e)   // "achar o controle": a última vez que cada controle foi usado
        runCatching { br.paulo.tvlauncher.observer.SofyGuardTv.key(this, e) }   // Sofy: perdido / tecla presa (só conta)
        Rotinas.tecla()   // rotina "desligar se ninguém mexeu há N min" (só grava a hora; ver Rotinas.kt)
        // Desligar sozinha: toda tecla conta como "alguém está usando"; com o aviso na tela, a tecla só o cancela.
        if (AutoDesligar.tecla(e)) return true
        // Cuidar de longe (77): segurar a tecla de ajuda 3 s. Toque curto passa; só depois dos 3 s a tecla é nossa.
        if (CuidarDeLongeTv.tecla(this, e)) return true
        if (AvisoTv.teclaOk(e)) return true   // OK com um recado da família na tela: "❤ Vi" (quem mandou fica sabendo)
        if (AvisoTv.teclaVoltar(e)) return true   // VOLTAR com um recado/aviso na tela: fecha o aviso, não o filme
        if (HoraDormirTv.tecla(this, e)) return true   // hora de dormir: VOLUME + não passa do teto
        SomNavegacaoTv.tecla(this, e)   // clique de navegação (só nas telas do launcher, se ligado)
        return BotoesControle.tratar(this, e)
    }

    override fun onInterrupt() {}
}
