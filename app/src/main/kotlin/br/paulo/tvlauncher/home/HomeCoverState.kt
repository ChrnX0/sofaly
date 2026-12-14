package br.paulo.tvlauncher.home

import android.graphics.Bitmap
import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.player.Posicao

/**
 * As capas da HOME e a arte do último filme e da última série, com a ficha curta deles. Saíram da MainActivity
 * (refatoração G, 07/12/2026) sem mudar nada: HomeCovers, HomeContinueLoad e HomeAppFill gravam (fora da tela, na fila dos apps),
 * HomeCrossRefresh, HomeCrossWorlds e HomeCrossIcons leem. A régua de imagens mede `porPacote` e `arteAtalho` com os nomes antigos.
 */
internal class HomeCoverState {
    // Banner (ou cor) por pacote, lido uma vez e FORA da thread da tela (06/11: ler na hora do foco engasgava a HOME).
    val porPacote = java.util.concurrent.ConcurrentHashMap<String, Pair<Bitmap?, IntArray>>()
    /** Últimos apps com a capa em foco e os apps por uso (o mais usado primeiro): quais capas ficam (CoverKeep, apararCapas). */
    val recentes = ArrayList<String>()
    @Volatile var porUso: List<String> = emptyList()
    // Arte do último filme e da última série no fundo (12/11/2026): endereço -> imagem, para não baixar/decodificar de novo
    // a cada volta à HOME. E a ficha curta deles, para o destaque (lidas em preencherContinuar, fora da tela).
    val arteAtalho = java.util.concurrent.ConcurrentHashMap<IconeApp.Tipo, Pair<String, Bitmap>>()
    @Volatile var fichaFilme: PlayerArmazem.FichaHome? = null
    @Volatile var fichaSerie: PlayerArmazem.FichaHome? = null
    @Volatile var posicoes: Map<String, Posicao> = emptyMap()
    /** O cartão "Para ver" (ParaVer, #1583): lido em preencherContinuar, fora da tela; null = nada marcado. */
    @Volatile var paraVer: br.paulo.tvlauncher.player.ParaVer.Resumo? = null
    /** O que continua nos OUTROS apps (Watch Next, WatchNextTv.cartoesContinuar): o primeiro, o nome do app e quantos são. */
    class OutrosApps(val cartao: WatchNextTv.Cartao, val app: String, val total: Int)
    @Volatile var outros: OutrosApps? = null
    var pedida: String? = null   // o pacote cuja capa a tela espera (se o foco andar, a que chegar atrasada não aparece)
}
