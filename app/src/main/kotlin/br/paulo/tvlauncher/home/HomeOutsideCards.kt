package br.paulo.tvlauncher.home

import android.content.Context
import android.graphics.drawable.Drawable
import br.paulo.tvlauncher.screensaver.PluginCartao

/**
 * O que outros apps e plugins põem na HOME: os cartões que os apps publicam (AppChannels) e a vitrine da proposta B,
 * a camada dos widgets e os cartões dos plugins com as imagens deles. Saíram da MainActivity (refatoração G,
 * 08/12/2026) sem mudar nada: HomeCrossItems e HomeContinueLoad gravam (os cartões fora da tela, na fila dos apps),
 * HomeCrossRefresh, HomeCrossWorlds, HomeAllApps e HomeCrossBuild leem. A régua de imagens mede `imagensPlugin` com o nome antigo.
 */
internal class HomeOutsideCards {
    /** Cartões que os outros apps publicam (AppChannels), lidos com o Continuar. */
    @Volatile var apps: List<AppChannels.Card> = emptyList()
    /** Os desenhos das capas desses cartões que estão na barra agora. */
    val capas = BarCovers()
    /** A vitrine da proposta B (AppShowcase), no alto à direita. */
    var vitrine: AppShowcase? = null
    /** A camada dos widgets de outros apps na HOME (PluginWidgetsTv.Camada). */
    var widgets: PluginWidgetsTv.Camada? = null
    /** Cartões dos plugins permitidos (PluginsTv), da última leitura na filaApps. */
    @Volatile var plugins: List<PluginCartao.Cartao> = emptyList()
    /** Imagens dos cartões de plugin (v2), por "pacote|uri". Trocadas junto com [plugins]. */
    @Volatile var imagensPlugin: Map<String, Drawable> = emptyMap()
}

/**
 * O desenho da capa de cada cartão da barra, o MESMO objeto entre uma atualização e outra da cruz (24/12/2026). A cruz é
 * remontada a cada minuto; com um desenho novo por vez, todo cartão parecia ter mudado (HomeCruz.definir e
 * StripLayer.acompanhar comparam o ícone pelo objeto): com o foco numa capa a arte do item era refeita por minuto.
 * [atualizar] abraça uma montagem: o que ela não pedir sai da memória. Só na thread da tela.
 */
internal class BarCovers {
    private class Capa(val poster: String?, val reserva: Drawable?, val desenho: PosterDrawable)
    private var antes: Map<Long, Capa> = emptyMap()
    private var agora = HashMap<Long, Capa>()

    fun <T> atualizar(montar: () -> T): T {
        agora = HashMap()
        return montar().also { antes = agora }
    }

    fun de(ctx: Context, cartao: AppChannels.Card, reserva: Drawable?): PosterDrawable =
        (antes[cartao.id]?.takeIf { it.poster == cartao.poster && it.reserva === reserva }?.also { it.desenho.pedirSeFalta() }
            ?: Capa(cartao.poster, reserva, PosterDrawable(ctx, cartao.poster, reserva))).also { agora[cartao.id] = it }.desenho
}
