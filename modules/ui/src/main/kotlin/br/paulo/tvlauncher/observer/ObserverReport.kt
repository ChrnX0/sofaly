package br.paulo.tvlauncher.observer

import br.paulo.tvlauncher.logFailure
import android.content.Context
import br.paulo.tvlauncher.TimeText
import br.paulo.tvlauncher.optText
import br.paulo.tvlauncher.player.OnDemand
import br.paulo.tvlauncher.player.OnDemandTv
import org.json.JSONObject

/*
 * O relatório do Observador para o adb (`EXTRAS --es o observer`, [report]) e para a ferramenta MCP `observer`
 * ([reportJson]), fora de ObserverTv.kt (fase 5 da refatoração G, 09/12/2026, sem mudar comportamento). Só leitura.
 */

/**
 * O mesmo retrato do [report], em JSON, para a ferramenta MCP `observer`: sinais (valor, unidade, idade), o que o
 * juiz vê agora (limites fixos + linha de base), o normal desta hora de cada sinal ("normal", quando já aprendido), recados na fila e as [logMax] linhas mais novas do registro. Só leitura.
 */
fun ObserverTv.reportJson(ctx: Context, logMax: Int = 30): org.json.JSONObject {
    val agora = System.currentTimeMillis()
    val snap = ObserverStore.blackBox.snapshot()
    val sinais = org.json.JSONObject()
    val (hw, hd) = ObserverStore.hours(agora)
    val b = runCatching { ObserverStore.baseline(ctx.getSharedPreferences(ObserverStore.PREFS, Context.MODE_PRIVATE)) }.logFailure("TvLauncher.Observer", "base").getOrNull()
    for ((s, r) in snap.entries.sortedBy { it.key.ordinal })
        sinais.put(s.name, org.json.JSONObject().put("value", r.value).put("unit", s.unit)
            .put("age_s", (agora - r.at) / 1000).put("in_black_box", ObserverStore.blackBox.series(s).size)
            .apply { b?.expected(s, hw, hd)?.let { c -> put("normal", Math.round(c.mean)).put("normal_samples", c.n) } })
    val agoraJson = org.json.JSONArray()
    for (f in ObserverCore.judge(snap, agora, b, hw, hd))
        agoraJson.put(org.json.JSONObject().put("kind", f.kind.name).put("severity", f.severity.name).put("why", f.why))
    val log = ObserverCore.readLog(ctx.getSharedPreferences(ObserverStore.PREFS, Context.MODE_PRIVATE).getString("log", null), agora)
    val logNovo = org.json.JSONArray()
    for (i in 0 until minOf(logMax, log.length())) logNovo.put(log.get(i))
    return org.json.JSONObject()
        .put("phase", 3).put("acts", true).put("running", running)
        .put("quiet_start_hour", runCatching { ObserverStore.quietStart(ctx) }.getOrDefault(ObserverHabit.DEFAULT_HOUR))
        .put("signals", sinais).put("now", agoraJson)
        .put("notes", ObserverCore.toJson(ObserverStore.notes(ctx)))
        .put("morning", runCatching { morning(ctx).toJson() }.logFailure("TvLauncher.Observer", "morning").getOrNull() ?: org.json.JSONObject.NULL)
        .put("packages", runCatching { packages(ctx).toJson() }.logFailure("TvLauncher.Observer", "packages").getOrNull() ?: org.json.JSONObject.NULL)
        .put("trials", runCatching { org.json.JSONArray(ObserverTrial.toJson(ObserverTrial.fromJson(ctx.getSharedPreferences(ObserverStore.PREFS, Context.MODE_PRIVATE).getString("trials", null)))) }.logFailure("TvLauncher.Observer", "trials").getOrNull() ?: org.json.JSONArray())
        .put("checks", runCatching { org.json.JSONObject().apply { checks(ctx).forEach { (c, v) -> put(c.name, v) } } }.logFailure("TvLauncher.Observer", "checks").getOrNull() ?: org.json.JSONObject.NULL)
        .put("on_demand", runCatching { org.json.JSONArray(OnDemand.toJson(OnDemandTv.entries(ctx))) }.logFailure("TvLauncher.Observer", "on_demand").getOrNull() ?: org.json.JSONArray())
        .put("google_home_trim", runCatching { GoogleHomeTrimTv.json(ctx) }.logFailure("TvLauncher.Observer", "google_home_trim").getOrNull() ?: org.json.JSONObject.NULL)
        .put("apps", runCatching { AppProfileTv.report(ctx) }.logFailure("TvLauncher.Observer", "apps").getOrNull() ?: org.json.JSONObject.NULL)
        .put("self_check", runCatching { selfCheckJson(ctx) }.logFailure("TvLauncher.Observer", "self_check").getOrNull() ?: org.json.JSONObject.NULL)
        .put("house_norms", runCatching { SofyNormsTv.json(ctx) }.logFailure("TvLauncher.Observer", "house_norms").getOrNull() ?: org.json.JSONObject.NULL)
        .put("ai_rules", runCatching { SofyRulesTv.json(ctx) }.logFailure("TvLauncher.Observer", "ai_rules").getOrNull() ?: org.json.JSONObject.NULL)
        .put("learning", runCatching { SofyLearnTv.json(ctx) }.logFailure("TvLauncher.Observer", "learning").getOrNull() ?: org.json.JSONObject.NULL)
        .put("habits", runCatching { SofyHabitsTv.json(ctx) }.logFailure("TvLauncher.Observer", "habits").getOrNull() ?: org.json.JSONObject.NULL)
        .put("today", runCatching { SofyAnswersTv.todayJson(ctx) }.logFailure("TvLauncher.Observer", "today").getOrNull() ?: org.json.JSONArray())
        .put("repair", runCatching { SofyRepairTv.reportJson(ctx) }.logFailure("TvLauncher.Observer", "repair").getOrNull() ?: org.json.JSONObject())
        .put("lessons", runCatching { SofyLessonsTv.json(ctx) }.logFailure("TvLauncher.Observer", "lessons").getOrNull() ?: org.json.JSONObject())
        .put("version_guard", runCatching { JSONObject(ctx.getSharedPreferences(ObserverStore.PREFS, Context.MODE_PRIVATE).getString("version_guard", null)!!) }.getOrNull() ?: org.json.JSONObject.NULL)
        .put("events", runCatching { SofyBusTv.json(ctx) }.logFailure("TvLauncher.Observer", "events").getOrNull() ?: org.json.JSONObject.NULL)
        .put("last_drop", runCatching { org.json.JSONObject(ctx.getSharedPreferences(ObserverStore.PREFS, Context.MODE_PRIVATE).getString("last_drop", null)!!) }.getOrNull() ?: org.json.JSONObject.NULL)
        .put("controllers", runCatching { ControllerBatteryTv.json() }.logFailure("TvLauncher.Observer", "controllers").getOrNull() ?: org.json.JSONArray())
        .put("night_plan", runCatching { org.json.JSONArray(SofyNight.plan(ObserverStore.quietStart(ctx), br.paulo.tvlauncher.backup.BackupNoturno.horarioEscolhido(ctx)).map {
            org.json.JSONObject().put("task", it.task.name).put("at", TimeText.minuteOfDay24(it.minuteOfDay)).put("learned", it.learned) }) }.logFailure("TvLauncher.Observer", "night_plan").getOrNull() ?: org.json.JSONArray())
        .put("log_total", log.length()).put("log", logNovo)
}

fun ObserverTv.report(ctx: Context): String = buildString {
    val agora = System.currentTimeMillis()
    appendLine("Observer (fase 3: observa, aprende, registra e desfaz congelamento que quebrou algo). ativa=${running}")
    val hab = ObserverStore.habit(ctx)
    appendLine("madrugada começa às ${hab.quietStart()}h; uso por hora (0-23): " +
        (0 until 24).joinToString(" ") { h -> hab.hour(h)?.let { "${Math.round(it.use * 100)}%" } ?: "-" })
    appendLine("sinais (último valor, idade):")
    val snap = ObserverStore.blackBox.snapshot()
    if (snap.isEmpty()) appendLine("  nenhum ainda (o primeiro chega com a amostra de rede, até 5 min)")
    for ((s, r) in snap.entries.sortedBy { it.key.ordinal })
        appendLine("  ${s.name} = ${r.value} ${s.unit} (${(agora - r.at) / 1000} s, ${ObserverStore.blackBox.series(s).size} na caixa-preta)")
    val (hw, hd) = ObserverStore.hours(agora)
    val f = ObserverCore.judge(snap, agora, ObserverStore.base, hw, hd)
    appendLine("agora: " + if (f.isEmpty()) "tudo normal" else f.joinToString("; ") { "${it.kind} [${it.severity}] ${it.why}" })
    val m = morning(ctx)
    appendLine("manhã: " + if (m.night == null) "sem sonda nas últimas 20 h" else
        "noite de ${java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale.ROOT).format(m.night!!.at)} contra ${m.compared} anteriores; " +
        m.items.joinToString("; ") { "${it.signal.name} ${it.tonight} (normal ${it.usual}) ${it.change}" } +
        "; achados 24 h: ${m.events24h.ifEmpty { null } ?: "nenhum"}")
    runCatching { packages(ctx) }.logFailure("TvLauncher.Observer", "pacotes").getOrNull()?.let { inv ->
        appendLine("pacotes${if (inv.complete) "" else " (só os visíveis: versão sem QUERY_ALL_PACKAGES)"}: ${inv.total} (${inv.system} de sistema, ${inv.frozen.size} congelados); por risco ${inv.byRisk}; " +
            "sem ficha ${inv.unknown.size}" + inv.unknown.take(20).joinToString("") { "\n  ? ${it.name}${if (it.system) " (sistema)" else ""}" })
    }
    val provas = ObserverTrial.fromJson(ctx.getSharedPreferences(ObserverStore.PREFS, Context.MODE_PRIVATE).getString("trials", null))
    appendLine("provas: " + if (provas.isEmpty()) "nenhuma" else provas.joinToString("; ") { "${it.pkg} há ${(agora - it.at) / 60_000} min" })
    appendLine("conferências: " + runCatching { checks(ctx).entries.joinToString(" ") { "${it.key.name}=${it.value}" } }.logFailure("TvLauncher.Observer", "conferencias").getOrDefault("?"))
    appendLine(runCatching { OnDemandTv.report(ctx) }.logFailure("TvLauncher.Observer", "sob demanda").getOrDefault("sob demanda: ?"))
    appendLine(runCatching { GoogleHomeTrimTv.report(ctx) }.logFailure("TvLauncher.Observer", "launcher do Google").getOrDefault("launcher do Google: ?"))
    val n = ObserverStore.notes(ctx)
    appendLine("recados na fila: ${n.size}" + n.joinToString("") { "\n  ${it.kind} ${it.severity}${if (it.seen) " (visto)" else ""}" })
    val log = ObserverCore.readLog(ctx.getSharedPreferences(ObserverStore.PREFS, Context.MODE_PRIVATE).getString("log", null), agora)
    appendLine("registro (${log.length()} linhas, as 10 mais novas):")
    for (i in 0 until minOf(10, log.length())) {
        val o = log.getJSONObject(i)
        appendLine("  ${java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale.ROOT).format(o.getLong("at"))} " +
            "${o.optText("event")} ${o.optText("kind")}: ${o.optText("why")}")
    }
}
