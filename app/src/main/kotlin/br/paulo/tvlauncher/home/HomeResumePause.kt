package br.paulo.tvlauncher.home

import android.content.Intent
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.LauncherApp
import br.paulo.tvlauncher.HelpOtherHomesActivity
import br.paulo.tvlauncher.MainActivity
import br.paulo.tvlauncher.home.HomeConstants.FOCO_TOPO_VALE_MS
import br.paulo.tvlauncher.home.HomeConstants.ateAViradaDoMinuto
import br.paulo.tvlauncher.ModoSeguro
import br.paulo.tvlauncher.ModoSimples
import br.paulo.tvlauncher.ModoSimplesActivity
import br.paulo.tvlauncher.atualizarFotoPerfil
import br.paulo.tvlauncher.avaliarSemInternet
import br.paulo.tvlauncher.backup.MudarDeTv
import br.paulo.tvlauncher.desligarPrevia
import br.paulo.tvlauncher.family.AgendaPerfisTv
import br.paulo.tvlauncher.family.ModoHospede
import br.paulo.tvlauncher.fundoDaCampainha
import br.paulo.tvlauncher.ligarPrevia
import br.paulo.tvlauncher.motivoDeRecriar
import br.paulo.tvlauncher.network.CasaHA
import br.paulo.tvlauncher.observer.ColdOpenDefer
import br.paulo.tvlauncher.observer.DesempenhoTv
import br.paulo.tvlauncher.preencherApps
import br.paulo.tvlauncher.reorganizar

/**
 * A HOME entrando e saindo da frente: [voltarAFrente] é o onResume depois do super (prévia, Ilha, widgets, avisos, modo
 * seguro, hóspede, recriar se algo mudou lá fora, apps, Continuar e foco da volta) e [sairDaFrente] é o onPause depois do
 * super (solta o que o onResume ligou e guarda onde estava o foco). Saíram de MainActivity.kt em 08/12/2026 sem mudar nada
 * (só `::capa.isInitialized` virou [MainActivity.capaPronta], que é a mesma conta, porque fora da classe o Kotlin não a deixa).
 */
internal fun MainActivity.voltarAFrente() {
    parada = false
    // "Descansar a tela" (sons para dormir) com a HOME ainda fechada: o pedido chega no onCreate, não no
    // onNewIntent; vale aqui, com a HOME já na frente (revisão de 01/12/2026).
    if (intent?.getBooleanExtra(EXTRA_DESCANSAR, false) == true) {
        intent.removeExtra(EXTRA_DESCANSAR); window.decorView.postDelayed({ if (!isFinishing) descansarAgora() }, 800)
    }
    // Troca que chegou com a HOME parada (#712): vale agora, com a HOME na frente e acesa.
    recriarPendente?.let { m -> recriarPendente = null; recriar("pendente_$m"); if (recriando) return }
    desligarPrevia()   // na frente de novo: o onResume abaixo já confere a aparência
    homeNaFrente = true
    atualizarGuiaNoFundo()   // guia velho ou ausente: baixa fora da tela (no máximo 1 pedido por hora)
    // A fila da Ilha que chegou com outro app na frente: dita na volta, depois que a janela já está à vista (no
    // próprio onResume o ViewRootImpl ainda pode estar parado e descartar o anúncio).
    ui.postDelayed({ if (!isDestroyed && homeNaFrente) anunciarIlhaPendente() }, 600)
    dimmer.resume()   // a home que vai escurecendo no lugar do descanso (28/11/2026)
    ui.removeCallbacks(tarefasIlha.progresso); ui.postDelayed(tarefasIlha.progresso, ateAViradaDoMinuto())
    // A HOME foi recriada (pouca memória) e o pedido de PIN de um app travado veio no Intent do onCreate.
    br.paulo.tvlauncher.home.TravaCartaoTv.doIntent(intent)?.let { abrir(it) }
    // "Abrir ao ligar" do menu do card é a escolha de "Ao ligar a TV" (StartupApp): quem abre é o BootReceiver e, ao
    // acordar, o ouvinte do StartupApp (caça 03/12/2026: antes eram dois sistemas e este abria só no boot, após 1 s).
    // #541: "Ajudar outras casas" aceito sob um texto mais velho já parou de mandar; pergunta de novo, uma vez, só com a
    // HOME na frente (nunca por cima de quem está assistindo).
    ui.postDelayed({ if (!isDestroyed && homeNaFrente) HelpOtherHomesActivity.reaskIfChanged(this) }, 2_000)
    // O host guarda UMA view por widget: só depois da tela de edição (que cria as dela) a HOME recria as suas.
    br.paulo.tvlauncher.home.PluginWidgetsTv.ouvir(this)
    deFora.widgets?.let { if (br.paulo.tvlauncher.home.PluginWidgetsTv.editou) { br.paulo.tvlauncher.home.PluginWidgetsTv.editou = false; it.recriar() } else it.atualizar() }
    recongelarPendentes()   // "congelar de novo ao voltar" (Todos os apps, 20/11/2026)
    avisosDoArmazenamento()   // pen drive tirado e memória quase cheia (HomeResumeWork)
    SonsCruz.naFrente = true
    conferirDormirNaCruz()   // o timer de sono pode ter mudado no painel rápido
    // A campainha entra na Ilha na hora e, se pedido no Ajuste fino, a câmera dela vira o fundo por 2 min.
    CasaHA.aoTocarCampainha = { ui.post { if (ilha.pilula != null) atualizarIlha(); fundoDaCampainha() } }
    if (ilha.pilula != null) {
        ui.removeCallbacks(tarefasIlha.tique); ui.post(tarefasIlha.tique)
        ui.removeCallbacks(tarefasIlha.gira); if (ilha.passo != 0) ui.postDelayed(tarefasIlha.gira, BarraIlha.CRESCER_MS)
    }
    // A tela acendeu com a HOME ainda pausada (o Android retoma a HOME logo depois do SCREEN_ON): a logo entra agora.
    if (telaEstado.splashPendenteAte > 0L) {
        if (android.os.SystemClock.elapsedRealtime() <= telaEstado.splashPendenteAte) SplashOverlay.show(this)
        telaEstado.splashPendenteAte = 0L
    }
    if (desviadaParaSegura) return
    ModoSeguro.aoRetomarHome(this)   // 30 s de pé = a HOME firmou (zera a conta de quedas seguidas)
    ModoHospede.talvezBoasVindas(this)   // modo hóspede: boas-vindas uma vez por estadia
    ModoHospede.conferirSaida(this)      // e a saída que passou com a TV fora da tomada
    MudarDeTv.abrirFilaSePendente(this)  // elevação 19.7: veio tudo de outra TV; a fila dos apps abre uma vez
    // Agenda da família (degrau 2): a troca de perfil que passou com a TV desligada (o alarme não veio).
    // Abertura a frio: espera o 1º quadro da HOME (ColdOpenDefer); nas voltas seguintes roda na hora.
    ColdOpenDefer.later(LauncherApp.ADIAR_MS) {
        if (!isDestroyed) Fundo.rodar("agenda-perfis") {
            if (AgendaPerfisTv.conferir(applicationContext)) runOnUiThread { if (!isDestroyed) { atualizarFotoPerfil(); reorganizar() } }
        }
    }
    // Tema, idioma, fundo ou layout trocados lá fora (Configurações, Ajuste fino): refaz a HOME (HomePreview).
    motivoDeRecriar()?.let { recriar(it); return }
    // Modo simples (12/11/2026, ideia 10; desligado por padrão): a HOME vira a tela de cards grandes.
    if (ModoSimples.ligado(this)) {
        try { startActivity(Intent(this, ModoSimplesActivity::class.java)); return } catch (_: Exception) { /* não abriu o modo simples: segue para a home normal logo abaixo */ }
    }
    DesempenhoTv.ligar(this)   // conta o tempo de cada quadro da HOME, numa thread própria (DesempenhoTv)
    ligarMovimento()
    preencherApps()
    preencherContinuar()
    // Acordou com a logo: a pergunta espera a logo sair (esperaQuemVe); sem logo, na hora, como antes.
    esperaQuemVe(0L).let { ms -> if (ms > 0L) { ui.removeCallbacks(tarefaQuemVe); ui.postDelayed(tarefaQuemVe, ms) } else talvezPerguntarQuemVe() }
    // Foco na barra de cima ao sair: volta nela só se foi um passeio curto (Configurações, perfil). Depois de muito tempo
    // fora (descanso de tela, um filme inteiro) quem volta quer o conteúdo: a cruz (Sala, 18/11/2026: acordou do
    // descanso com o foco na bolinha do perfil, e a 1ª seta andava na barra).
    if (focoTopo != null && pausadaEm > 0L && android.os.SystemClock.elapsedRealtime() - pausadaEm > FOCO_TOPO_VALE_MS) {
        focoTopo = null
        cruz?.requestFocus()
    }
    if (voltarAoPerfil) bolinhaPerfil?.requestFocus()
    else if (focoTopo?.isShown == true) focoTopo?.requestFocus()
    ligarPilulasEClima()   // clima, pílulas do topo e seus ouvintes (HomeForegroundTasks; o onPause solta)
    avaliarSemInternet()    // ideia 88
    servicosAoVoltar()   // serviços, agendamentos, fichas, cópia diária e DNS (HomeResumeWork)
}

/** O resto do onPause (ver [voltarAFrente]). */
internal fun MainActivity.sairDaFrente() {
    ligarPrevia()
    homeNaFrente = false
    dimmer.pause()
    br.paulo.tvlauncher.home.PluginWidgetsTv.parar()
    SonsCruz.naFrente = false
    ui.removeCallbacks(tarefasIlha.tique); ui.removeCallbacks(tarefasIlha.gira); ui.removeCallbacks(tarefasIlha.progresso)
    CasaHA.aoTocarCampainha = null
    ModoSeguro.aoPausarHome()
    ui.removeCallbacks(tarefaQuemVe)
    if (desviadaParaSegura) return
    // Os chips da ilha moram na gaveta (fora da barra de cima), mas contam como topo: a volta depois de muito tempo
    // fora devolve o foco à cruz e a gaveta fecha (Revisão do #829).
    focoTopo = currentFocus?.takeIf { f -> generateSequence(f.parent) { it.parent }.any { it === topoRaiz } || naGaveta(f) }
    pausadaEm = android.os.SystemClock.elapsedRealtime()
    DesempenhoTv.aoPesado = null
    DesempenhoTv.desligar(this)
    if (capaPronta) capa.parar()   // zoom da cena: não fica pedindo quadro com a HOME por trás de um app
    soltarPilulasEClima()   // o par do ligarPilulasEClima do onResume (HomeForegroundTasks)
    ui.removeCallbacks(tarefaSemInternet)
    menuAberto?.dismiss()
}
