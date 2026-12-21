package br.paulo.tvlauncher.home

import android.content.Intent
import android.view.View
import android.widget.LinearLayout
import br.paulo.tvlauncher.AvisoTv
import br.paulo.tvlauncher.ConfigLauncherActivity
import br.paulo.tvlauncher.DiagnosticoActivity
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.MainActivity
import br.paulo.tvlauncher.Timer
import br.paulo.tvlauncher.abrirBusca
import br.paulo.tvlauncher.abrirCanalQueComeca
import br.paulo.tvlauncher.voltarAoCanal
import br.paulo.tvlauncher.alarm.Aniversarios
import br.paulo.tvlauncher.atualizarPilulasCartoes
import br.paulo.tvlauncher.pilula
import br.paulo.tvlauncher.resources.R

/**
 * As pílulas da cápsula de avisos do topo, depois do despertador: timer, lista vencendo, jogo do Meu time, aniversário,
 * lembrete da casa, contagem regressiva, sem internet e status do seu serviço. Cada uma começa escondida; as tarefas de
 * HomePillTasks e HomePills mostram e preenchem. [lpPilula] é o tamanho de pílula da montarTela (HomeScreenBuild.kt).
 * Saiu de HomeScreenBuild.kt em 08/12/2026 sem mudar nada.
 */
internal fun MainActivity.montarPilulasDeAviso(lpPilula: () -> LinearLayout.LayoutParams) {
    // Timer (05/11/2026): mais uma pílula na mesma linha, depois do despertador. OK nela cancela. Some sem timer
    // (ver HomePillTasks.timer).
    pilulas.txtTimer = texto(Estilo.Leitura.DICA, Estilo.TEXTO, fonteUi).apply { includeFontPadding = false }
    pilulas.timer = pilula(IconeApp(IconeApp.Tipo.TIMER), vidro = false).apply {
        visibility = View.GONE
        addView(pilulas.txtTimer)
        setOnClickListener {
            // Ideia 31: OK cancela o timer que acaba primeiro; sem timer, para o cronômetro e mostra quanto marcou.
            if (Timer.cancelarProximo(this@montarPilulasDeAviso)) AvisoTv.rapido(this@montarPilulasDeAviso, getString(R.string.tm_titulo_timer), getString(R.string.tm_timer_cancelado), 4)
            else Timer.pararCronometro(this@montarPilulasDeAviso)?.let { AvisoTv.rapido(this@montarPilulasDeAviso, getString(R.string.tm_crono), getString(R.string.tm_crono_marcou, it), 4) }
            ui.removeCallbacks(tarefasPilulas.timer); ui.post(tarefasPilulas.timer)
        }
    }
    pilulas.avisos.addView(pilulas.timer, lpPilula())

    // Lista de TV perto de vencer (11/11/2026, visto no 1 Play): "Playon vence em 3 dias". OK abre a área Conta.
    // Some quando nenhuma lista vence nos próximos 7 dias (ver atualizarPilulaVencimento).
    pilulas.txtVencimento = texto(Estilo.Leitura.DICA, Estilo.ATENCAO, fonteUi).apply { includeFontPadding = false }
    pilulas.vencimento = pilula(vidro = false).apply {
        visibility = View.GONE
        addView(pilulas.txtVencimento)
        setOnClickListener { startActivity(Intent(this@montarPilulasDeAviso, ConfigLauncherActivity::class.java).putExtra(ConfigLauncherActivity.EXTRA_ABA, ConfigLauncherActivity.ABA_CONTA)) }
    }
    pilulas.avisos.addView(pilulas.vencimento, lpPilula())
    // Ideia 12: o próximo jogo do "Meu time" (24 h) na mesma cápsula, sem fileira nova. OK abre a busca ("Hoje na TV").
    pilulas.txtJogo = texto(Estilo.Leitura.DICA, Estilo.TEXTO, fonteUi).apply { includeFontPadding = false }
    pilulas.jogo = pilula(IconeApp(IconeApp.Tipo.TV), vidro = false).apply {
        visibility = View.GONE
        addView(pilulas.txtJogo)
        setOnClickListener { abrirBusca() }
    }
    pilulas.avisos.addView(pilulas.jogo, lpPilula())
    // IlhaCanal (15/12/2026): saiu do player há pouco = "Voltar para <canal>"; OK volta ao canal.
    pilulas.txtVoltar = texto(Estilo.Leitura.DICA, Estilo.TEXTO, fonteUi).apply { includeFontPadding = false }
    pilulas.voltar = pilula(IconeApp(IconeApp.Tipo.TV), vidro = false).apply {
        visibility = View.GONE
        addView(pilulas.txtVoltar)
        setOnClickListener { voltarAoCanal() }
    }
    pilulas.avisos.addView(pilulas.voltar, lpPilula())
    // IlhaCanal: programa de canal favorito/recente começa em até 10 min; OK abre o canal.
    pilulas.txtComeca = texto(Estilo.Leitura.DICA, Estilo.TEXTO, fonteUi).apply { includeFontPadding = false }
    pilulas.comeca = pilula(IconeApp(IconeApp.Tipo.TV), vidro = false).apply {
        visibility = View.GONE
        addView(pilulas.txtComeca)
        setOnClickListener { abrirCanalQueComeca() }
    }
    pilulas.avisos.addView(pilulas.comeca, lpPilula())
    // Ideia 93: "🎂 Hoje é aniversário de tia Rosa · 80 anos" (véspera e dia, lista do painel). OK mostra todos num aviso.
    pilulas.txtAniversario = texto(Estilo.Leitura.DICA, Estilo.TEXTO, fonteUi).apply { includeFontPadding = false }
    pilulas.aniversario = pilula(vidro = false).apply {
        visibility = View.GONE
        addView(pilulas.txtAniversario)
        setOnClickListener {
            val todos = Aniversarios.textos(this@montarPilulasDeAviso)
            if (todos.isNotEmpty()) AvisoTv.rapido(this@montarPilulasDeAviso, getString(R.string.an_rotulo), todos.joinToString("\n"), 8)
        }
    }
    pilulas.avisos.addView(pilulas.aniversario, lpPilula())
    // Cartões próprios (HomeCards, 18/11/2026): lembrete da casa no dia e contagem regressiva na última semana.
    pilulas.txtLembreteCasa = texto(Estilo.Leitura.DICA, Estilo.TEXTO, fonteUi).apply { includeFontPadding = false }
    pilulas.lembreteCasa = pilula(IconeLinha(IconeLinha.Tipo.RECADO), vidro = false).apply {
        visibility = View.GONE
        addView(pilulas.txtLembreteCasa)
        setOnClickListener {
            Fundo.rodar { val t = HomeCardsTv.textosLembretes(this@montarPilulasDeAviso); ui.post { if (t.isNotEmpty()) AvisoTv.rapido(this@montarPilulasDeAviso, getString(R.string.hc_lembrete_rotulo), t.joinToString("\n"), 8) } }
        }
    }
    pilulas.avisos.addView(pilulas.lembreteCasa, lpPilula())
    pilulas.txtContagem = texto(Estilo.Leitura.DICA, Estilo.TEXTO, fonteUi).apply { includeFontPadding = false }
    pilulas.contagem = pilula(IconeLinha(IconeLinha.Tipo.CALENDARIO), vidro = false).apply {
        visibility = View.GONE
        addView(pilulas.txtContagem)
    }
    pilulas.avisos.addView(pilulas.contagem, lpPilula())
    // Ideia 88: "Sem internet · Funcionam: pendrive, Na rede, Gravações". Primeira da cápsula (é o que mais importa
    // quando aparece). OK abre o Diagnóstico, que explica a queda em uma frase. Ver avaliarSemInternet.
    semRede.txt = texto(Estilo.Leitura.DICA, Estilo.ATENCAO, fonteUi).apply { includeFontPadding = false }
    semRede.pilula = pilula(IconeApp(IconeApp.Tipo.SEM_REDE, Estilo.ATENCAO), vidro = false).apply {
        visibility = View.GONE
        addView(semRede.txt)
        setOnClickListener { startActivity(Intent(this@montarPilulasDeAviso, DiagnosticoActivity::class.java)) }
    }
    pilulas.avisos.addView(semRede.pilula, 0, lpPilula())
    // Status do seu serviço (HomeCards): só aparece quando um endereço cadastrado para de responder. OK mostra todos.
    pilulas.txtServico = texto(Estilo.Leitura.DICA, Estilo.ATENCAO, fonteUi).apply { includeFontPadding = false }
    pilulas.servico = pilula(IconeApp(IconeApp.Tipo.SEM_REDE, Estilo.ATENCAO), vidro = false).apply {
        visibility = View.GONE
        addView(pilulas.txtServico)
        setOnClickListener {
            Fundo.rodar {
                HomeCardsTv.testarServicos(this@montarPilulasDeAviso, forcar = true)
                val fora = HomeCardsTv.foraDoArTodos(this@montarPilulasDeAviso)
                // Contas de TV cujo servidor não responde (07/12/2026): a frase inteira, com o que fazer.
                val listas = runCatching { br.paulo.tvlauncher.player.ServidorSaude.avisos(this@montarPilulasDeAviso) }.getOrDefault(emptyList())
                    .map { br.paulo.tvlauncher.player.FaixaServidorFora.texto(this@montarPilulasDeAviso, it) }
                val linhas = listas + fora.map { getString(R.string.hc_servico_fora, it) }
                ui.post { atualizarPilulasCartoes(); if (linhas.isNotEmpty()) AvisoTv.rapido(this@montarPilulasDeAviso, getString(R.string.hc_servico_rotulo), linhas.joinToString("\n"), 8) }
            }
        }
    }
    pilulas.avisos.addView(pilulas.servico, 1, lpPilula())
}
