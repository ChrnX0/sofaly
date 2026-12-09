package br.paulo.tvlauncher

import br.paulo.tvlauncher.alarm.NightVolume
import br.paulo.tvlauncher.alarm.NoiteCasa
import br.paulo.tvlauncher.home.CruzLogica
import br.paulo.tvlauncher.listen.CruzOuvir
import br.paulo.tvlauncher.listen.IconeOuvir
import br.paulo.tvlauncher.listen.MenuSom
import br.paulo.tvlauncher.listen.SleepNoise
import br.paulo.tvlauncher.resources.R

// Sons para dormir da tela Rádio (01/12/2026, SleepNoise): prateleiras, timer do ruído e descansar a tela. Saiu de
// RadioActivity.kt (refatoração G, fase 5) sem mudar nada do que faz; a cor de cada ruído ficou lá (corRuido).

internal fun RadioActivity.minutoAgora(): Int = java.util.Calendar.getInstance().let { it.get(java.util.Calendar.HOUR_OF_DAY) * 60 + it.get(java.util.Calendar.MINUTE) }

/** Agora é a noite da casa ([NoiteCasa], a mesma do Não perturbe e do teto de volume)? */
internal fun RadioActivity.naNoite(): Boolean = NightVolume.naNoite(minutoAgora(), NoiteCasa.inicio(this), NoiteCasa.fim(this))

internal fun RadioActivity.nomeRuido(c: SleepNoise.Cor) = getString(when (c) {
    SleepNoise.Cor.BRANCO -> R.string.sn_white
    SleepNoise.Cor.ROSA -> R.string.sn_pink
    SleepNoise.Cor.MARROM -> R.string.sn_brown
})

internal fun RadioActivity.detRuido(c: SleepNoise.Cor) = getString(when (c) {
    SleepNoise.Cor.BRANCO -> R.string.sn_white_det
    SleepNoise.Cor.ROSA -> R.string.sn_pink_det
    SleepNoise.Cor.MARROM -> R.string.sn_brown_det
})

/** "Fades out in 25 min", ou "No timer". */
internal fun RadioActivity.faltaRuido(s: OuvirServico): String {
    val m = SleepNoise.minutosRestantes(s.dormirAte, android.os.SystemClock.elapsedRealtime())
    return if (m > 0) getString(R.string.sn_ends_in, m) else getString(R.string.sn_no_timer)
}

internal fun RadioActivity.prateleiraDormir(noite: Boolean): CruzOuvir.Prateleira {
    val atual = ruido
    return CruzOuvir.Prateleira("dormir", getString(R.string.sn_shelf), IconeOuvir.Tipo.DORMIR, SleepNoise.Cor.entries.map { c ->
        val esta = atual == c
        val estado = when {
            esta && OuvirServico.instancia?.pausado == true -> getString(R.string.ouv_pausado)
            esta -> "● " + getString(R.string.ouv_tocando_agora)
            else -> null
        }
        CruzOuvir.Item("sn:" + c.name, nomeRuido(c), CruzLogica.linhas(estado, detRuido(c)), IconeOuvir.Tipo.DORMIR, cor = corRuido(c),
            abrir = { escolherTimer(c, noite) })
    })
}

/** O que toca é ruído: Pausar/Continuar, Som (o timer, [MenuSom]), Descansar a tela e Parar. */
internal fun RadioActivity.prateleiraTocandoRuido(s: OuvirServico, c: SleepNoise.Cor) =
    CruzOuvir.Prateleira("tocando", getString(R.string.ouv_prat_tocando), IconeOuvir.Tipo.TOCANDO, listOf(
        CruzOuvir.Item("pausar", getString(if (s.pausado) R.string.ouv_continuar else R.string.ouv_pausar),
            CruzLogica.linhas(nomeRuido(c), faltaRuido(s)), if (s.pausado) IconeOuvir.Tipo.CONTINUAR else IconeOuvir.Tipo.PAUSAR,
            abrir = { OuvirServico.instancia?.alternar() }),
        CruzOuvir.Item("som", getString(R.string.som_titulo), faltaRuido(s), IconeOuvir.Tipo.DORMIR,
            abrir = { MenuSom.abrir(this) { montar() } }),
        CruzOuvir.Item("descansar", getString(R.string.sn_rest), getString(R.string.sn_rest_det), IconeOuvir.Tipo.SAIR,
            abrir = { descansarTela() }),
        CruzOuvir.Item("parar", getString(R.string.ra_parar), getString(R.string.sn_stop_det), IconeOuvir.Tipo.PARAR,
            abrir = { OuvirServico.instancia?.parar() }),
    ))

/**
 * O timer do ruído [c]: "até a noite acabar (07:00)" no topo (só dentro da noite), 15/30/60/90 min e sem timer. A
 * última escolha fica marcada (prefs "ouvir", no backup). Escolher toca.
 */
internal fun RadioActivity.escolherTimer(c: SleepNoise.Cor, noite: Boolean) {
    val ops = SleepNoise.opcoes(noite)
    val fim = NoiteCasa.fim(this)
    val itens = ops.map { o ->
        when (o) {
            SleepNoise.ATE_FIM_DA_NOITE -> getString(R.string.sn_until_night_end, TimeText.minuteOfDay(fim))
            SleepNoise.SEM_TIMER -> getString(R.string.sn_no_timer)
            else -> getString(R.string.pl_dormir_min, o)
        } as CharSequence
    }
    val prefs = getSharedPreferences(RadioActivity.PREFS, android.content.Context.MODE_PRIVATE)
    val ultimo = prefs.getInt(RadioActivity.CHAVE_RUIDO_MIN, if (noite) SleepNoise.ATE_FIM_DA_NOITE else 30)
    val foco = ops.indexOf(ultimo).takeIf { it >= 0 } ?: ops.indexOf(30)
    Estilo.lista(this, nomeRuido(c), itens, listOf(foco), focoInicial = foco, separarUltimo = true, rodape = getString(R.string.sn_footer)) { i ->
        val escolha = ops[i]
        // A noite acabou com a lista aberta (6:59 -> 7:00): não vira "daqui a 20 horas" nem fecha calada; toca 30 min
        // (revisão do #809).
        val ms = SleepNoise.duracaoMs(escolha, minutoAgora(), NoiteCasa.inicio(this), fim)
            ?: SleepNoise.duracaoMs(30, minutoAgora(), NoiteCasa.inicio(this), fim) ?: (30 * 60_000L)
        prefs.edit().putInt(RadioActivity.CHAVE_RUIDO_MIN, escolha).apply()
        OuvirServico.tocarRuido(this, c, ms)
        mexeu()
    }
}

/**
 * Descansar a tela: o :player não tem adb próprio, então pede à HOME (MainActivity, extra "descansar"), que abre o
 * protetor de tela pelo shell (ou o modo ambiente). O protetor mostra o que o Ouvir toca; a tela escurece, não apaga.
 */
internal fun RadioActivity.descansarTela() {
    descansando = true
    runCatching {
        startActivity(TvScreens.intent(this, TvScreens.MAIN)
            .putExtra(TvScreens.MAIN_EXTRA_REST, true).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
