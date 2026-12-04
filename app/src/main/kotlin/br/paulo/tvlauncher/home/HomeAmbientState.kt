package br.paulo.tvlauncher.home

import android.view.View

/**
 * Modo ambiente e a tela da TV apagando/acendendo: relógio do ambiente, tecla a engolir, o vigia da tela, os tempos
 * de dormir e acordar, a pergunta "Quem está vendo?" e a logo pendente.
 * Refatoração G (04/12/2026): estes campos estavam soltos na MainActivity só para um arquivo alcançar; agora ficam
 * juntos aqui e a MainActivity guarda um só ([br.paulo.tvlauncher.MainActivity.ambienteEstado]). Mesmos tipos e valores
 * iniciais.
 */
internal class HomeAmbientState {
    var relogioAmbiente: View? = null
    /** Tecla que tirou do modo ambiente: o "soltar" dela também é engolido (senão o OK abriria o item). */
    var engolirTecla = -1
    var vigiaTela: android.content.BroadcastReceiver? = null
    /** Quando foi o último Voltar na HOME (Voltar duplo = protetor de tela). */
    var ultimoVoltar = 0L
    var apagouEm = 0L
    var acendeuEm = 0L
    var dormiuMs = 0L
    var perguntouNestaVez = true   // começa true: abrir o launcher não é "ligar a TV"
    /** Até quando (elapsedRealtime) a logo ainda entra no onResume depois de a tela acender; 0 = nada pendente. */
    var splashPendenteAte = 0L
}
