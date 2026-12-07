package br.paulo.tvlauncher.home

import br.paulo.tvlauncher.home.HomeAppLoader.Item

/**
 * O estado da tela "Todos os apps": escondidos liberados nesta abertura, pasta aberta, filtro da Biblioteca e os
 * dados lidos fora da tela.
 * Refatoração G (04/12/2026): estes campos estavam soltos na MainActivity só para um arquivo alcançar; agora ficam
 * juntos aqui e a MainActivity guarda um só ([br.paulo.tvlauncher.MainActivity.todosEstado]). Mesmos tipos, valores
 * iniciais e @Volatile.
 */
internal class AllAppsState {
    /** Os escondidos aparecem nesta abertura da tela (o PIN foi certo). Fechar a tela tranca de novo. */
    var escondidosLiberados = false
    /** "Todos os apps": a pasta aberta (id de AppFolders; null = nenhuma) e o filtro da Biblioteca (AllAppsLayout). */
    var pastaAberta: String? = null
    var filtroTodos = AllAppsLayout.Filter.ALL
    @Volatile var dadosTodos: DadosTodos? = null
}

/** O que custa disco/IPC, lido fora da tela a cada abertura: categoria das fichas, apps de sistema e congelados. */
internal class DadosTodos(val sistema: Set<String>, val congelados: List<Item>)
