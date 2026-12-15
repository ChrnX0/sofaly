package br.paulo.tvlauncher.home

import android.view.View
import br.paulo.tvlauncher.MainActivity
import br.paulo.tvlauncher.Timer
import br.paulo.tvlauncher.atualizarAvisos
import br.paulo.tvlauncher.atualizarPilulaAlarme
import br.paulo.tvlauncher.atualizarPilulaVoltar
import br.paulo.tvlauncher.image.Images
import br.paulo.tvlauncher.listen.TocandoAgoraTv
import br.paulo.tvlauncher.mostrarTocando

/**
 * As tarefas que mantêm vivas as pílulas do topo da HOME: o timer que anda a cada segundo, o "Tocando agora" (ideia 75)
 * e os ouvintes que refazem as pílulas do despertador e do timer quando alguém muda de fora.
 * Saíram da MainActivity na refatoração G (08/12/2026) com o mesmo comportamento; a MainActivity liga e solta no ciclo de vida.
 */
internal class HomePillTasks(private val a: MainActivity) {
    /** Atualiza o "⏱ 4:32" a cada segundo enquanto a HOME está na frente e há timer; some quando não há. */
    val timer = object : Runnable {
        override fun run() {
            val t = Timer.pilula(a)   // o próximo timer, "+N" e o cronômetro (ideia 31)
            if (t == null) {
                if (a.pilulas.timer.hasFocus()) a.focoPadrao()   // o foco não pode ficar num texto invisível
                a.pilulas.timer.visibility = View.GONE
                a.atualizarAvisos()
                return
            }
            a.pilulas.txtTimer.text = t
            // Com as asas o texto fica escondido (só o ícone): o leitor de tela lê o tempo por aqui (Revisão, v481261:
            // ficava "1:00:00 · teste" parado).
            a.pilulas.timer.contentDescription = t
            a.pilulas.timer.visibility = View.VISIBLE
            a.atualizarAvisos()
            // Na volta do segundo: o texto anda junto com o relógio, sem pular números.
            a.ui.postDelayed(this, 1000 - (System.currentTimeMillis() % 1000) + 20)
        }
    }

    /**
     * Despertador ou timer criado ou apagado de fora (MCP, painel, celular) com a HOME na tela: a pílula só mudava na
     * próxima volta à HOME (teste na Sala, 15/11/2026: alarme apagado e timer criado pelo MCP não apareciam).
     * A MainActivity registra os dois no onResume e solta no onPause (o SharedPreferences guarda o ouvinte por referência
     * fraca: quem segura é este objeto, que vive no campo tarefasPilulas).
     */
    val ouvinteAlarmes = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        a.ui.post { runCatching { a.atualizarPilulaAlarme() } }
    }
    val ouvinteTimer = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        a.ui.post { a.ui.removeCallbacks(timer); a.ui.post(timer) }
    }

    /** Releitura da pílula "Voltar para <canal>" logo depois da volta à HOME ([IlhaCanal.RELEITURAS_MS]). */
    val voltar = Runnable { a.atualizarPilulaVoltar() }

    /** Agenda as releituras; o onPause tira as que faltam (removeCallbacks com o mesmo Runnable). */
    fun agendarVoltar() {
        a.ui.removeCallbacks(voltar)
        for (ms in IlhaCanal.RELEITURAS_MS) a.ui.postDelayed(voltar, ms)
    }

    // Context da aplicação (04/12/2026): o binder que o sistema guardar não segura a HOME.
    val vigiaTocando by lazy {
        TocandoAgoraTv.Vigia(a.applicationContext) { a.ui.removeCallbacks(tocando); a.ui.post(tocando) }
    }

    /** Lê o que toca fora da thread da tela e mostra ou esconde a pílula. Pausada e visível: confere de novo em 1 min. */
    val tocando = Runnable {
        // Só com a HOME na frente (o vigia religa no onResume): a volta de 1 min seguia com a HOME por trás de um app e,
        // depois do onDestroy, o execute() na fila fechada derrubava o processo (caça r26, home_split-2).
        if (a.isDestroyed || !a.homeNaFrente) return@Runnable
        a.filaApps.execute {
            val p = runCatching { TocandoAgoraTv.paraHome(a) }.getOrNull()
            val icone = if (p != null && p.capa == null) runCatching { Images.systemIcon("home/HomePillTasks", a.packageManager, p.pacote) }.getOrNull() else null
            a.ui.post { if (!a.isDestroyed) a.mostrarTocando(p, icone) }
        }
    }
}
