package br.paulo.tvlauncher.home

/**
 * Devolver a tela inicial ao Google e poder desfazer (02/12/2026, estudo dos rivais, oportunidade 5).
 *
 * Porquê: a avaliação negativa mais curtida do Super Smart TV Launcher é "não consigo sair" (267 pessoas); com o Device Owner
 * o Sofaly só sairia com restauração de fábrica. Isso afasta quem teria medo de experimentar.
 * Para quê: um botão em Configurações devolve a HOME ao launcher do Google (o Device Owner continua, só a HOME é solta), e abrir o
 * Sofaly pelo ícone na linha de apps do Google o põe de volta como tela inicial.
 * Como: um marcador "devolvida" que as três peças que seguram a HOME consultam: o botão HOME tratado pela
 * acessibilidade, o vigia de janelas e a HOME fixa do Device Owner. Estas funções só decidem; quem grava é o Home (:system).
 * O marcador mora em prefs própria, [PREFS], fora do backup (BackupConfig.ARQUIVOS) e do Desfazer (caça de defeitos,
 * 02/12/2026): na "launcher" o Desfazer o virava sem soltar nem refixar a HOME do dono, e o backup o levava para outra TV.
 * É estado DESTA TV, que só o Home.devolver/retomar muda (sempre junto com a HOME fixa do dono).
 */
object HomeHandoverRules {
    const val CHAVE = "home_devolvida"
    /** Prefs própria do marcador (não vai no backup nem no Desfazer). */
    const val PREFS = "home_handover"
    /** Onde o marcador morou no primeiro dia (#1014): lido uma vez só, na migração ([MIGRADO]). */
    const val PREFS_ANTIGA = "launcher"
    /** Já trouxe o marcador da [PREFS_ANTIGA]: depois disso uma cópia velha lá (backup antigo, Desfazer antigo) é ignorada. */
    const val MIGRADO = "migrado"

    /** O valor da migração: o que a prefs antiga dizia ([antigo] null = não havia marcador = não devolvida). */
    fun migrado(antigo: Boolean?): Boolean = antigo ?: false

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
