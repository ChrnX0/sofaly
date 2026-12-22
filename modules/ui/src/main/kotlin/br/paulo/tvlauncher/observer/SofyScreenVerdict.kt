package br.paulo.tvlauncher.observer

import br.paulo.tvlauncher.safeSummary
import android.content.Context
import android.util.Log

// O que a conferência noturna faz com cada tela lida (lição, revisor, conteúdo, caso). Saiu do SofyScreenCheckTv na fase 5
// da refatoração G, sem mudar nada.

internal fun SofyScreenCheckTv.analisar(app: Context, tela: SofyScreenCheck.Tela) {
    val nome = tela.nome
    // Lição da acessibilidade (#1035): focável sem nome para o TalkBack. Só anota, em sombra, com o nome da tela e a conta.
    SofyLessons.unnamedFocus(nome, tela.semNome)?.let { SofyLessonsTv.note(app, SofyLessons.Lesson.SCREEN_FOCUS_UNNAMED, it) }
    if (nome == HOME.first) {
        // Em sombra: só a lição, com os tipos de defeito (sem o texto: a HOME mostra nomes da casa), sem IA e sem caso.
        val achados = SofyScreenCheck.conferir(tela)
        if (achados.isEmpty()) { Log.i(TAG, "home: ok (${tela.caixas.size} textos)"); return }
        Log.w(TAG, SofyScreenCheck.resumo(nome, achados))
        // Quais peças e onde (#1176), sem o texto: a lição leva o primeiro encavalado; o registro, todos.
        SofyLessonsTv.note(app, SofyLessons.Lesson.HOME_SCREEN_DEFECT, SofyScreenCheck.detalheHome(achados))
        ObserverStore.logShadow(app, "home_defect", SofyScreenCheck.lugaresSemTexto(achados))
        return
    }
    // Revisor noturno (plano D, passo 3): regras aprendidas + IA do dono olhando o que a tela DIZ.
    runCatching { SofyRulesTv.onScreen(app, nome, tela.caixas.map { it.texto }, tela.lidaEm) }.onFailure { Log.w(TAG, "revisor: ${it.safeSummary()}") }
    // O que a Revisão ensinou (#502): o SENTIDO do que a tela diz (feriado de fora, evento repetido, "498783 h", 140%).
    runCatching { conteudo(app, tela) }.onFailure { Log.w(TAG, "conteúdo: ${it.safeSummary()}") }
    val achados = SofyScreenCheck.conferir(tela)
    if (achados.isEmpty()) { Log.i(TAG, "$nome: ok (${tela.caixas.size} textos)"); return }
    val resumo = SofyScreenCheck.resumo(nome, achados)
    Log.w(TAG, resumo)
    ObserverStore.logShadow(app, "self_defect", resumo)   // a tarefa diária abre a issue a partir daqui
    SofyRepairTv.signal(app, SofyRepair.Type.SCREEN_BROKEN, "screen:$nome", achados.first().defeito.name)
}

/**
 * Conferência do conteúdo ([SofyContentCheck]) com o que a TV sabe agora: país, agenda crua e agendas assinadas.
 * Defeito de dado (velho) vira INCOHERENT (o conserto atualiza os dados); o resto é de código e vai para o relato.
 * Ainda sem a temperatura e a chuva de agora no retrato (as regras que usam isso ficam caladas aqui).
 */
internal fun SofyScreenCheckTv.conteudo(app: Context, tela: SofyScreenCheck.Tela) {
    val agora = System.currentTimeMillis()
    val contas = br.paulo.tvlauncher.alarm.Agenda.contas(app)
    val retrato = SofyContentCheck.Retrato(
        pais = br.paulo.tvlauncher.alarm.FeriadosTv.pais(),
        eventos = br.paulo.tvlauncher.alarm.Agenda.eventos(app, contas, agora - 86_400_000L, agora + 14 * 86_400_000L, cru = true),
        agendas = br.paulo.tvlauncher.alarm.Agenda.agendasAssinadas(app, contas),
        relogio24h = br.paulo.tvlauncher.settings.ClockStyle.pattern(app).startsWith("HH"),
    )
    val todos = SofyContentCheck.conferir(listOf(tela), retrato)
    // Lições da caça de 02/12 (algarismos misturados, hora fora do formato): só anotam, em sombra, sem o texto.
    for (d in todos.map { it.defeito }.filter { it in SofyContentCheck.soSombra }.distinct()) {
        val l = when (d) {
            SofyContentCheck.Defeito.DIGITOS_MISTURADOS -> SofyLessons.Lesson.SCREEN_DIGITS_MIXED
            SofyContentCheck.Defeito.HORA_12H_SEM_AMPM -> SofyLessons.Lesson.SCREEN_CLOCK_NO_AMPM
            SofyContentCheck.Defeito.FRASE_COM_BURACO -> SofyLessons.Lesson.SCREEN_EMPTY_SLOT
            else -> SofyLessons.Lesson.SCREEN_CLOCK_FORMAT
        }
        SofyLessonsTv.note(app, l, tela.nome)
    }
    val achados = todos.filter { it.defeito !in SofyContentCheck.soSombra }
    if (achados.isEmpty()) return
    val resumo = SofyContentCheck.resumo(achados)
    Log.w(TAG, "${tela.nome}: $resumo")
    ObserverStore.logShadow(app, "self_defect", "conteúdo de ${tela.nome}: $resumo")
    for (a in achados.distinctBy { it.defeito }) {
        val tipo = if (a.defeito in SofyContentCheck.deDado) SofyRepair.Type.INCOHERENT else SofyRepair.Type.SCREEN_BROKEN
        SofyRepairTv.signal(app, tipo, "content:${tela.nome}:${a.defeito.name.lowercase()}", a.onde.take(80))
    }
}
