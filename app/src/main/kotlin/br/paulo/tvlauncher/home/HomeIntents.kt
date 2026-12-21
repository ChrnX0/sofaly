package br.paulo.tvlauncher.home

import android.content.Intent
import br.paulo.tvlauncher.MainActivity

/**
 * O que a HOME faz com um Intent novo (onNewIntent): app travado por PIN, "Descansar a tela" e o HOME de novo (foco e
 * cruz). Saiu do onNewIntent da MainActivity (G, 08/12/2026), que só chama isto depois do super e do
 * retomarSeAbertoPeloIcone.
 */
internal fun MainActivity.pedidoDoIntent(intent: Intent?) {
    // App travado por PIN aberto por outro caminho (busca, botão do controle, modo simples): pede o PIN aqui.
    TravaCartaoTv.doIntent(intent)?.let { abrir(it); return }
    // "Descansar a tela" do ruído para dormir (Rádio, no :player): protetor de tela agora, o som segue.
    if (intent?.getBooleanExtra(EXTRA_DESCANSAR, false) == true) { intent.removeExtra(EXTRA_DESCANSAR); descansarAgora(); return }
    if (intent?.hasCategory(Intent.CATEGORY_HOME) == true) {
        dimmer.acordarPedido()   // HOME desfaz o "Descansar a tela" pedido (a tecla vem pela acessibilidade)
        focoTopo = null
        voltarAoPerfil = false   // HOME de novo depois de bolinha > Configurações: o foco vai ao 1º app (home-12)
        // Cruz: HOME vai para Assistir; HOME de novo, para a TV (CruzLogica). Fecha o "Todos os apps".
        // Só o 2º passo (Assistir -> TV) com a HOME já na frente. Voltando de um app, o foco vai ao item que o abriu
        // (HomeCruz.voltarDoApp; dono, 18/11/2026: "deveria voltar no último app aberto").
        cruz?.let { c -> if (todosAbertos) fecharTodos(); if (homeNaFrente) c.home() else c.voltarDoApp(); c.requestFocus() }
    }
}
