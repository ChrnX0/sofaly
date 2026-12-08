package br.paulo.tvlauncher.home

import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import br.paulo.tvlauncher.listen.BarrasSom

/**
 * O estado da Ilha da HOME (refatoração G, 04/12/2026). Antes eram 34 campos `ilha*` soltos na MainActivity que só a
 * HomeIsland (e a montagem da cruz) usava; agora ficam juntos aqui e a MainActivity guarda um só ([MainActivity.ilha]).
 * Mesmos tipos, mesmos valores iniciais e o mesmo @Volatile dos que são lidos fora da thread da tela.
 */
class IslandState {
    /** ▲ que saiu da cruz para a barra (Ilha); se ele for SEGURADO, abre a Central em vez de ficar na barra. */
    var cimaDaCruz = false
    var centralAberta = false
    var pilula: LinearLayout? = null
    var extra: LinearLayout? = null
    var icone: ImageView? = null
    var barras: BarrasSom? = null
    var texto: TextView? = null
    var temp: TextView? = null
    var veu: View? = null
    var evento: BarraIlha.Evento? = null
    var fila: List<BarraIlha.Evento> = emptyList()
    /** A última fila da Ilha dita ao leitor de tela ([anunciarIlha]); null = fila vazia. */
    var anunciada: String? = null
    var passo = 0
    var pontoView: View? = null
    // Ilha com as asas só de ícones (barra única, 30/11/2026): o grupo do evento e o detalhe do item em foco.
    var eventoGrupo: View? = null
    var naFaixa = false        // foco na faixa de cima: a ilha mostra o detalhe do foco
    var semEvento = false      // nada a dizer (sem evento, ponto calmo): a ilha fica só com a hora
    var focoFio: View? = null
    var focoTexto: TextView? = null
    var trilho: LinearLayout? = null
    var contador: TextView? = null
    var hora: TextView? = null
    /** Lidos a cada minuto fora da thread da tela ([HomeIslandTasks.tique]): (texto, quando começa). */
    @Volatile var lembrete: Pair<String, Long>? = null
    @Volatile var agenda: Pair<String, Long>? = null
    /** UV muito alto agora (SunAlert) e quando o clima o mediu; a Ilha ignora depois de 90 min. */
    @Volatile var uv: Pair<Int, Long>? = null
    @Volatile var ceu: Pair<String, br.paulo.tvlauncher.weather.NightSky.Kind>? = null
    /** Recado da Sofy na Ilha e o resumo da manhã dela (lidos fora da tela em [lerFontesIlha]). */
    @Volatile var sofy: br.paulo.tvlauncher.observer.SofyTv.IslandLine? = null
    /** Recado não lido do mural para a Ilha (Brainstorm item 10). */
    @Volatile var recado: String? = null
    /** Retrospectiva da semana para a Ilha (SleepingIsland.resumo, lido em [lerFontesIlha]; o ano só no descanso). */
    @Volatile var resumo: String? = null
    @Volatile var sofyManha: br.paulo.tvlauncher.observer.SofyTv.IslandLine? = null
    @Volatile var indicadores: Set<BarraIlha.Indicador> = emptySet()
    var trilhoMostrado: BarraIlha.Trilho? = null
    /** Ilha que cresce: a faixa de baixo com o evento que chegou (sem dica de teclas); some em [BarraIlha.CRESCER_MS]. */
    var dica: TextView? = null
    /** Gaveta da ilha selecionável (HomeIslandDrawer.montarGaveta): data + os itens vivos, aberta com o foco na ilha. */
    var gaveta: LinearLayout? = null
}
