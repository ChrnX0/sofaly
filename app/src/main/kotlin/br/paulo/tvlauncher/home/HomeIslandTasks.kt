package br.paulo.tvlauncher.home

import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.MainActivity
import br.paulo.tvlauncher.atualizarPilulaAlarme
import br.paulo.tvlauncher.atualizarPilulaComeca
import br.paulo.tvlauncher.atualizarPilulaJogo
import br.paulo.tvlauncher.atualizarPilulaVoltar
import br.paulo.tvlauncher.atualizarPilulasCartoes
import br.paulo.tvlauncher.recolherBarra

/**
 * As tarefas da Ilha e da barra que a HOME agenda na thread da tela (encolher a dica, rodízio da fila, tique do minuto,
 * progresso da barra e o resumo ao acordar). Saíram da MainActivity (refatoração G, 08/12/2026) sem mudar nada: mesmos
 * Runnables, guardados uma vez por HOME ([MainActivity.tarefasIlha]), então removeCallbacks continua achando o mesmo.
 */
internal class HomeIslandTasks(private val a: MainActivity) {
    val encolhe = Runnable { a.ilha.dica?.animate()?.alpha(0f)?.translationY(-a.dp(6).toFloat())?.setDuration(br.paulo.tvlauncher.DesignTokens.MS_FAST)?.start() }

    /**
     * Volta ao mais importante. A HOME não gira mais a fila sozinha (estudo de vieses, Paulo 10/12/2026: o texto que trocava
     * a cada 6 s no topo puxava o olho sem ninguém pedir). O que chega aparece na hora e cresce por [BarraIlha.CRESCER_MS];
     * depois disso a pílula volta ao primeiro da fila. O descanso de tela segue girando (lá é ambiente, ninguém está usando).
     */
    val gira: Runnable = object : Runnable {
        override fun run() {
            if (!a.homeNaFrente || a.ilha.passo == 0) return
            // Barra aberta (o foco está no botão do evento): não troca debaixo do foco; tenta de novo depois.
            if (!a.barraRecolhida) { a.ui.postDelayed(this, BarraIlha.CRESCER_MS); return }
            a.ilha.passo = 0; a.aplicarIlha()
        }
    }

    /**
     * A barra de progresso anda sozinha (Paulo, 30/11/2026: "a TV tem que ir carregando com o programa ao vivo"): refaz os
     * dados da cruz a cada minuto. Ids iguais = só atualiza no lugar (barra e textos). Vale na barra única e na cruz.
     */
    val progresso = object : Runnable {
        override fun run() {
            a.ui.removeCallbacks(this)
            if (!a.homeNaFrente || a.isDestroyed) return
            a.cruz?.silencioso = true
            try { a.atualizarCruz() } finally { a.cruz?.silencioso = false }
            a.ui.postDelayed(this, HomeConstants.ateAViradaDoMinuto())
        }
    }

    /** O dia (epochDay) em que as pílulas de jogo e despertador foram lidas pela última vez no [tique]. */
    private var diaDasPilulas = 0L

    /** A cada minuto: lembrete do guia, agenda de hoje e o trilho de estado (nada disso muda a arrumação da tela sozinho). */
    val tique = object : Runnable {
        override fun run() {
            if (!a.homeNaFrente || a.ilha.pilula == null) return
            a.conferirDormirNaCruz()
            // Virada do dia com a HOME na frente: o "amanhã 15:00" do jogo e o "hoje/amanhã" do despertador mudam à
            // meia-noite, e as pílulas só eram relidas no onResume (a Ilha lê o jogo da pílula).
            val dia = java.time.LocalDate.now().toEpochDay()
            if (diaDasPilulas != dia) {
                if (diaDasPilulas != 0L) { a.atualizarPilulaJogo(); a.atualizarPilulaAlarme() }
                diaDasPilulas = dia
            }
            // IlhaCanal: a volta ao canal vence em 2 min e o "Começa em X min" muda a cada minuto.
            a.atualizarPilulaVoltar(); a.atualizarPilulaComeca()
            a.filaApps.execute { runCatching { a.lerFontesIlha() }; a.ui.post { a.atualizarIlha() } }
            // Cartões (visto na Sala 19/11/2026): o serviço só era testado ao voltar à HOME, então com a TV parada na
            // tela inicial o "fora do ar" nunca aparecia. Aqui ele e a cotação seguem o próprio intervalo (5 min e 3 h).
            Fundo.rodar("cartoes-tique") {
                val mudou = runCatching { HomeCardsTv.testarServicos(a) }.getOrDefault(false) or
                    runCatching { HomeCardsTv.atualizarCotacoes(a) }.getOrDefault(false)
                if (mudou) a.ui.post { if (!a.isDestroyed) a.atualizarPilulasCartoes() }
            }
            a.ui.postDelayed(this, 60_000L)
        }
    }

    val acordou = Runnable {
        if (a.cruz?.hasFocus() != true) return@Runnable
        a.recolherBarra(true)
        // Manhã: o resumo da Sofy ("enquanto você dormia") vem antes do resumo de chegada; mostrado = visto.
        val manha = a.ilha.sofyManha
        if (manha != null) {
            a.ilha.sofyManha = null
            a.crescerIlhaTexto(manha.text, false)
            Fundo.rodar("sofy-manha") { runCatching { br.paulo.tvlauncher.observer.SofyTv.shown(a, manha) } }
        } else BarraIlha.resumoChegada(a.ilha.fila)?.let { a.crescerIlhaTexto(it, a.ilha.fila.any { e -> e.atencao }) }   // resumo de chegada
    }
}
