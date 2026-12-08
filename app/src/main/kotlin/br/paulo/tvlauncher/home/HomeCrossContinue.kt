package br.paulo.tvlauncher.home

import br.paulo.tvlauncher.listen.Podcasts
import br.paulo.tvlauncher.listen.Radios
import br.paulo.tvlauncher.player.PlayerArmazem

/**
 * O que o Continuar da cruz leu (TV ao vivo, Séries/Filmes, último canal, rádio, podcast e mídia dos apps). Saiu da
 * MainActivity (refatoração G, 07/12/2026) sem mudar nada: HomeContinueLoad e HomeCrossItems gravam (os @Volatile são lidos
 * fora da tela, na fila dos apps), HomeCrossRefresh monta a cruz com isto.
 */
internal class HomeCrossContinue {
    var temTv = false
    var temVod = false
    /** Modo infantil (lido fora da tela no preencherContinuar): o card da TV ao vivo oficial some (caça 02/12/2026). */
    @Volatile var infantil = false
    /** A 1ª leitura do player chegou (sem ela a cruz montaria sem a TV e pularia de lugar logo depois). */
    var lido = false
    var ultimoTv: PlayerArmazem.Ultimo? = null   // último canal + programas (lido no onResume, em preencherContinuar)
    /** Quando a TV foi vista por último: ordena o Continuar de Assistir. */
    var ultimoTvEm = 0L
    @Volatile var radio: Pair<Radios.Radio, Long>? = null
    @Volatile var podcast: Podcasts.Posicao? = null
    @Volatile var midia: List<HomeContinue.Media> = emptyList()
    /** O último título de cada app de mídia (para a linha de baixo do app na cruz) e quantos podcasts você segue. */
    @Volatile var midiaPorApp: Map<String, MidiaRecente.Registro> = emptyMap()
    @Volatile var assinados = 0
}
