package br.paulo.tvlauncher.home

import br.paulo.tvlauncher.MainActivity
import br.paulo.tvlauncher.Memoria
import br.paulo.tvlauncher.TesteHome
import br.paulo.tvlauncher.desligarPrevia

/**
 * A HOME saindo de vista e sendo desmontada: [sairDeVista] é o onStop depois do super (prévia, escondidos trancados, GPU
 * solta) e [desmontar] é o onDestroy antes do super (ganchos, ouvintes, filas e tarefas que seguravam a Activity morta).
 * Saíram de MainActivity.kt em 08/12/2026 sem mudar nada (só `aplicarTesteHome` passou de private a internal, para a
 * comparação de identidade daqui).
 */
internal fun MainActivity.sairDeVista() {
    parada = true
    desligarPrevia()   // coberta por uma tela opaca: a prévia não serve, o onResume confere na volta
    // Escondidos liberados pelo PIN trancam ao sair da HOME (no onStop, não no onPause: a caixa do PIN não tranca) (caça 02/12/2026).
    trancarEscondidos()
    // HOME fora da tela: o aviso UI_HIDDEN que o Android nunca manda a este processo (GpuTrim, etapa 4b da G).
    if (!isChangingConfigurations) br.paulo.tvlauncher.home.GpuTrim.soltar(Memoria.GPU_HOME_ESCONDIDA, "home parada")
}

internal fun MainActivity.desmontar() {
    if (TesteHome.aplicar === aplicarTesteHome) TesteHome.aplicar = null
    br.paulo.tvlauncher.home.PluginWidgetsTv.esquecer()
    desligarPrevia()
    br.paulo.tvlauncher.settings.Extras.parar(this, tarefasPrevia.ouvinteAjuste)
    br.paulo.tvlauncher.settings.BackgroundStyle.proximoFundo = null
    telaEstado.vigiaTela?.let { runCatching { unregisterReceiver(it) } }; telaEstado.vigiaTela = null
    rede.shutdownNow()
    ui.removeCallbacks(tarefasPilulas.tocando)   // a pílula Tocando agora não confere mais nada numa Activity morta
    // recreate() preserva a janela: os ouvintes do observador dela seguravam cada HOME velha (WindowListeners).
    ouvintesJanela.soltar()
    // Candidatas do vazamento da HOME recriada, atrás de chave até o retrato da Sala confirmar (HomeLeakFixes).
    if (br.paulo.tvlauncher.home.HomeLeakFixes.ligada("media_session")) tarefasPilulas.vigiaTocando.soltar()
    if (br.paulo.tvlauncher.home.HomeLeakFixes.ligada("imagens")) br.paulo.tvlauncher.home.HomeLeakFixes.soltarImagens(window.decorView)
    // Cada recriar() deixa uma Activity velha: o que ainda esperava na fila dela (encolher a dica da ilha, prévia do tema,
    // congelar atrás, religar a ilha) não pode rodar nem segurá-la na memória depois de morta.
    ui.removeCallbacksAndMessages(null)
    // Cada recriar() (troca de tema) cria uma Activity nova com a sua própria fila: sem isto a thread "Apps"
    // da Activity velha ficava viva para sempre. shutdown (não Now): deixa terminar uma carga em curso.
    filaApps.shutdown()
}
