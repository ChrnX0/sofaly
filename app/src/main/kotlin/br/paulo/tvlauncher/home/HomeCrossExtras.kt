package br.paulo.tvlauncher.home

/**
 * As linhas a mais dos itens TV e Jogos da cruz: o que está gravando, o próximo jogo do "Meu time", o guiaId achado
 * para o canal do último.json antigo (com a hora do último pedido do guia) e o último jogo usado. Saíram da
 * MainActivity (refatoração G, 08/12/2026) sem mudar nada: HomeContinueLoad, HomeAppFill e HomePills gravam (os da
 * fila dos apps, fora da tela), HomeCrossRefresh e HomeCovers leem.
 */
internal class HomeCrossExtras {
    /** "Globo até 22:05" enquanto grava (Gravacoes.resumoParaHome). */
    @Volatile var gravando: String? = null
    /** Próximo jogo do "Meu time" para a linha do item TV da cruz (HomeCards, chave CARTAO_PLACAR). */
    @Volatile var jogo: String? = null
    @Volatile var guiaPedidoEm = 0L
    @Volatile var guiaIdAchado: Pair<String, String>? = null   // canal -> guiaId (só para ultimo.json antigo)
    /** pacote e nome do jogo usado por último (UsageStats), ou null. Lido em preencherApps. */
    @Volatile var ultimoJogo: Pair<String, String>? = null
}
