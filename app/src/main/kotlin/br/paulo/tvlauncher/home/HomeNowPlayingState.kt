package br.paulo.tvlauncher.home

import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import br.paulo.tvlauncher.listen.BarrasSom

/**
 * A pílula "Tocando agora" da HOME (ideia 75): as views que a mostram e o que ela mostra agora. Saiu da MainActivity
 * (refatoração G, 07/12/2026); quem monta é HomeScreenBuild e quem preenche é HomePills.mostrarTocando. O vigia da
 * sessão de mídia e a tarefa que relê ficam na MainActivity, presos ao ciclo de vida dela.
 */
internal class HomeNowPlayingState {
    val pronta get() = ::capsula.isInitialized
    lateinit var capsula: LinearLayout
    lateinit var pilula: LinearLayout
    lateinit var capa: ImageView
    lateinit var barras: BarrasSom
    lateinit var titulo: TextView
    lateinit var sub: TextView
    var pacote: String? = null
    var nosso = false   // a pílula é a nossa rádio (OuvirServico), não outro app
    var tipoNosso = ""   // "radio" ou "podcast"
    var capaDe: String? = null   // pacote + título da capa na tela (não redesenha a mesma)
    /** O que o NOSSO som toca agora (tipo "radio"/"podcast" -> título): a linha de baixo de Rádio/Podcasts na cruz diz. */
    var ouvindoCruz: Pair<String, String>? = null
}
