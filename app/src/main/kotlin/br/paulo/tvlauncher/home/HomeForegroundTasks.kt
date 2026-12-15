package br.paulo.tvlauncher.home

import android.content.Context.MODE_PRIVATE
import br.paulo.tvlauncher.MainActivity
import br.paulo.tvlauncher.Prefs
import br.paulo.tvlauncher.atualizarPilulaAlarme
import br.paulo.tvlauncher.atualizarPilulaAniversario
import br.paulo.tvlauncher.atualizarPilulaComeca
import br.paulo.tvlauncher.atualizarPilulaJogo
import br.paulo.tvlauncher.atualizarPilulaVoltar
import br.paulo.tvlauncher.atualizarPilulaVencimento
import br.paulo.tvlauncher.atualizarPilulasCartoes
import br.paulo.tvlauncher.mostrarClimaSalvo
import br.paulo.tvlauncher.pararVigiaRede
import br.paulo.tvlauncher.vigiarRedeParaClima

/*
 * O par liga/solta das pílulas do topo e do clima (refatoração G, 08/12/2026): o onResume liga, o onPause solta,
 * as mesmas tarefas e ouvintes de antes, na mesma ordem. Ficam lado a lado para que um ouvinte novo entre e saia junto.
 */

/** Com a HOME na frente: clima salvo na hora, ciclos do clima/eclipse/timer, pílulas atualizadas e os ouvintes de fora. */
internal fun MainActivity.ligarPilulasEClima() {
    mostrarClimaSalvo()   // na hora, antes de qualquer rede
    ui.post(tarefasClima.clima)
    ui.post(tarefasClima.eclipse)
    ui.post(tarefasPilulas.timer)
    tarefasPilulas.vigiaTocando.ligar()   // ideia 75: pílula Tocando agora, por aviso das sessões de mídia
    atualizarPilulaAlarme()   // o alarme pode ter mudado na tela do despertador
    atualizarPilulaVencimento()
    atualizarPilulaJogo()
    atualizarPilulaVoltar()
    tarefasPilulas.agendarVoltar()   // o player grava a saída depois deste onResume (outro processo, no onStop dele)
    atualizarPilulaComeca()
    atualizarPilulaAniversario()
    atualizarPilulasCartoes(buscar = true)
    getSharedPreferences(Prefs.LAUNCHER, MODE_PRIVATE).registerOnSharedPreferenceChangeListener(tarefasClima.ouvinteLocal)
    getSharedPreferences(Prefs.DESPERTADOR, MODE_PRIVATE).registerOnSharedPreferenceChangeListener(tarefasPilulas.ouvinteAlarmes)
    getSharedPreferences(Prefs.TIMER, MODE_PRIVATE).registerOnSharedPreferenceChangeListener(tarefasPilulas.ouvinteTimer)
    vigiarRedeParaClima()   // busca o clima assim que a rede subir no boot, sem esperar o ciclo de 5 min
}

/** HOME atrás de outra tela: solta as mesmas tarefas, a busca pendente por lugar, os ouvintes e o vigia da rede. */
internal fun MainActivity.soltarPilulasEClima() {
    ui.removeCallbacks(tarefasClima.clima)
    ui.removeCallbacks(tarefasClima.buscaPorLugar)
    ui.removeCallbacks(tarefasClima.eclipse)
    ui.removeCallbacks(tarefasPilulas.timer)
    ui.removeCallbacks(tarefasPilulas.voltar)
    ui.removeCallbacks(tarefasPilulas.tocando)
    tarefasPilulas.vigiaTocando.desligar()
    getSharedPreferences(Prefs.LAUNCHER, MODE_PRIVATE).unregisterOnSharedPreferenceChangeListener(tarefasClima.ouvinteLocal)
    getSharedPreferences(Prefs.DESPERTADOR, MODE_PRIVATE).unregisterOnSharedPreferenceChangeListener(tarefasPilulas.ouvinteAlarmes)
    getSharedPreferences(Prefs.TIMER, MODE_PRIVATE).unregisterOnSharedPreferenceChangeListener(tarefasPilulas.ouvinteTimer)
    pararVigiaRede()
}
