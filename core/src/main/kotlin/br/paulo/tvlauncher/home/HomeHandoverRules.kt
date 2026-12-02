package br.paulo.tvlauncher.home

/**
 * Devolver a tela inicial ao Google e poder desfazer (02/12/2026, estudo dos rivais, oportunidade 5).
 *
 * Porquê: a avaliação negativa mais curtida do Super Smart TV Launcher é "não consigo sair" (267 pessoas); com o Device Owner
 * o Sofaly só sairia com restauração de fábrica. Isso afasta quem teria medo de experimentar.
 * Para quê: um botão em Configurações devolve a HOME ao launcher do Google (o Device Owner continua, só a HOME é solta), e abrir o
 * Sofaly pelo ícone na linha de apps do Google o põe de volta como tela inicial.
 * Como: um marcador "devolvida" (prefs do launcher) que as três peças que seguram a HOME consultam: o botão HOME tratado pela
 * acessibilidade, o vigia de janelas e a HOME fixa do Device Owner. Estas funções só decidem; quem grava é o Home (:system).
 */
object HomeHandoverRules {
    const val CHAVE = "home_devolvida"

    /** Só seguramos a HOME (botão, vigia, HOME fixa) com o launcherx ativo E sem a HOME ter sido devolvida. */
    fun seguraHome(launcherxAtivo: Boolean, devolvida: Boolean): Boolean = launcherxAtivo && !devolvida

    /** A HOME fixa do Device Owner só é reposta quando não foi devolvida. */
    fun fixaHomeDoDono(devolvida: Boolean): Boolean = !devolvida

    /**
     * Abrir o Sofaly "pelo ícone" (linha de apps do Google: ação MAIN + categoria LEANBACK_LAUNCHER, sem HOME) com a HOME devolvida
     * é a pessoa dizendo que quer o Sofaly de volta. Aberto como HOME (botão, boot) não retoma: seria o Google que nos chamou.
     */
    fun retomaPeloIcone(devolvida: Boolean, categorias: Set<String>): Boolean =
        devolvida && "android.intent.category.LEANBACK_LAUNCHER" in categorias && "android.intent.category.HOME" !in categorias
}
