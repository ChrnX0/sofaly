package br.paulo.tvlauncher.home

import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/**
 * As pílulas do topo da HOME (2ª cápsula "avisos": despertador, timer, lista vencendo, jogo, aniversário, cartões
 * próprios, serviço) e os textos delas. Saíram da MainActivity (refatoração G, 07/12/2026): HomeScreenBuild (e HomeAlertPills) monta,
 * HomePills preenche, HomeIsland leva para a gaveta da ilha. As tarefas que reagendam (timer) ficam na MainActivity.
 */
internal class HomePillViews {
    lateinit var avisos: LinearLayout   // 2ª cápsula do topo: despertador, timer e lista vencendo
    lateinit var alarme: LinearLayout
    lateinit var txtAlarme: TextView   // "⏰ amanhã 6:30" na pílula do despertador
    lateinit var timer: LinearLayout
    lateinit var txtTimer: TextView   // "4:32" na pílula do timer enquanto um timer corre (ver Timer.kt)
    lateinit var vencimento: LinearLayout
    lateinit var txtVencimento: TextView
    lateinit var jogo: LinearLayout
    lateinit var txtJogo: TextView
    // Ilha de canal (IlhaCanal, 15/12/2026): "Voltar para <canal>" e "Começa em X min" do favorito
    lateinit var voltar: LinearLayout
    lateinit var txtVoltar: TextView
    lateinit var comeca: LinearLayout
    lateinit var txtComeca: TextView
    /** Canal e chave do aviso "Começa em" mostrado agora (o OK abre o canal e dispensa a chave). */
    var comecaCanal: String? = null
    var comecaChave: String? = null
    lateinit var aniversario: LinearLayout
    lateinit var txtAniversario: TextView
    // Cartões próprios da tela inicial (HomeCards, 18/11/2026)
    lateinit var cotacao: LinearLayout
    lateinit var txtCotacao: TextView
    lateinit var lembreteCasa: LinearLayout
    lateinit var txtLembreteCasa: TextView
    lateinit var contagem: LinearLayout
    lateinit var txtContagem: TextView
    lateinit var servico: LinearLayout
    lateinit var txtServico: TextView
    /** Cartões tirados da barra aberta por falta de espaço (ver o ajuste da esquerda); a Ilha ainda os mostra. */
    val cortadas = mutableSetOf<View>()
}
