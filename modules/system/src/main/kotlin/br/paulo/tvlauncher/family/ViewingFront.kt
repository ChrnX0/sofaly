package br.paulo.tvlauncher.family

import br.paulo.tvlauncher.privilege.JanelaNaFrente

/**
 * O que a pessoa está vendo, para as regras da família (caça 02/12/2026): a última janela que muda a frente
 * ([KidsBreak.mudaAFrente]). O teclado, a voz, o painel das Configurações do Google e um diálogo por cima do player não
 * mudam: ao fechar, a tela de baixo não manda evento novo. Antes só a pausa infantil guardava isto (revisão do #801); o
 * tempo de tela por dia lia o [JanelaNaFrente] e parava de contar depois de uma busca com o teclado.
 * Quem escreve: KidsBreakTv.frente (no :ui, que sabe se as Configurações estão translúcidas), chamado pelo serviço de
 * acessibilidade a cada janela ANTES das regras, e o KidsBreakTv.aoConectar (a tela de agora, com o processo novo).
 * Quem lê: a pausa infantil e o TempoTelaTv.
 */
object ViewingFront {
    /** Pacote e classe juntos: as duas leituras não podem vir de janelas diferentes. */
    @Volatile private var frente: Pair<String, String?>? = null

    val pacote: String? get() = frente?.first

    fun set(pacote: String, classe: String?) { frente = pacote to classe }

    /** A frente de agora; antes da 1ª janela vista neste processo, a do [JanelaNaFrente]. */
    fun atual(): Pair<String?, String?> = frente ?: (JanelaNaFrente.pacote to JanelaNaFrente.classe)

    /**
     * A classe da frente, só se ela for do [pacote] dado (a janela de verdade agora); senão null. Para quem só tem o
     * pacote (TravaRelogio.aoMudarHora): sem a classe, as nossas telas de assistir (player, Filmes, Séries, TV ao vivo)
     * passavam como HOME e ficavam abertas na hora de dormir (revisão de 02/12/2026).
     */
    fun classeDe(pacote: CharSequence?, frente: Pair<String?, String?> = atual()): String? =
        if (pacote != null && frente.first == pacote.toString()) frente.second else null
}
