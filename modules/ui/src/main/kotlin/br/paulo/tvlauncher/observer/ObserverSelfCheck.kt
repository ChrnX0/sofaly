package br.paulo.tvlauncher.observer

import br.paulo.tvlauncher.safeSummary
import br.paulo.tvlauncher.ClockAge
import br.paulo.tvlauncher.TvShell
import br.paulo.tvlauncher.TvOwner
import android.app.ActivityManager
import android.content.Context
import android.os.SystemClock
import android.util.Log
import br.paulo.tvlauncher.ComunidadeApps
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.optText
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.Rotinas
import br.paulo.tvlauncher.TimeText
import br.paulo.tvlauncher.family.Diario
import br.paulo.tvlauncher.player.OnDemand
import br.paulo.tvlauncher.player.OnDemandTv
import br.paulo.tvlauncher.network.HistoricoRede
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean

/*
 * Autoexame da Sofy (ideia 38) e guarda de cada versão (ideia 5): saiu do ObserverTv.kt (refatoração G, fase 5) sem
 * mudar nada. São extensões de [ObserverTv]; a parte que mexe no estado continua presa no mesmo monitor (synchronized(ObserverTv)),
 * como o antigo @Synchronized.
 */

private const val SELF_CHECK_GAP_MS = 6 * 3_600_000L
@Volatile private var lastSelfCheck = 0L

/** Quanto tempo o processo principal está de pé (o que a Sofy pode cobrar de cada peça). */
internal fun ObserverTv.upSince(now: Long): Long = runCatching {
    now - (SystemClock.elapsedRealtime() - android.os.Process.getStartElapsedRealtime())
}.getOrDefault(now)

private fun ObserverTv.pulse(ctx: Context, now: Long): SofySelfCheck.Pulse {
    val p = ctx.getSharedPreferences(ObserverStore.PREFS, Context.MODE_PRIVATE)
    val log = ObserverCore.readLog(p.getString("log", null), now)
    var night = 0L
    for (i in 0 until log.length()) {
        val o = log.getJSONObject(i)
        if (o.optText("event") == "night" || o.optText("event") == "night_skipped") { night = maxOf(night, o.optLong("at")) }
    }
    return SofySelfCheck.Pulse(
        now = now, upSince = upSince(now),
        interactive = ctx.getSystemService(android.os.PowerManager::class.java)?.isInteractive == true,
        lastReadingAt = ObserverStore.blackBox.snapshot().values.maxOfOrNull { it.at } ?: 0L,
        appsEventsAt = p.getLong("apps_events_at", 0L),
        startsTries = p.getInt("apps_starts_tries", 0), startsAt = p.getLong("apps_starts_at", 0L),
        startsLastResult = p.getString("apps_starts_last", "").orEmpty(),
        lastNightAt = night, lastEventAt = SofyBusTv.events(ctx).lastOrNull { it.source != SofyBus.Source.SOFY }?.at ?: 0L)
}

/**
 * A Sofy se acusa (ideia 38): a cada [SELF_CHECK_GAP_MS], na batida da rede. Defeito NOVO (que não estava na
 * conferência anterior) vai ao registro ("self_defect"), ao Diário e ao barramento; o que sumiu, "self_ok".
 */
fun ObserverTv.selfCheck(ctx: Context) {
    val now = System.currentTimeMillis()
    if (!selfCheckLocked(ctx, now)) return
    val app = ctx.applicationContext
    // Fora da trava do ObserverTv (revisor, 25/11/2026): estas vão à rede (até dezenas de segundos sem internet) e
    // leem as fichas dos apps; com a trava presa, o juiz e o logShadow do funil de teclas ficavam esperando.
    runCatching { SofyHouseTv.daily(app, now) }.onFailure { Log.w(TAG, "casa: ${it.safeSummary()}") }   // ideias 27, 29 e 31
    runCatching { SofyGuardTv.daily(app, now) }.onFailure { Log.w(TAG, "guarda: ${it.safeSummary()}") }   // ideias 46 e 48
    runCatching { SofyShareTv.daily(app, now) }.onFailure { Log.w(TAG, "lições entre TVs: ${it.safeSummary()}") }   // ideia 40
    runCatching { SofyCommunityTv.daily(app, now) }.onFailure { Log.w(TAG, "fichas comunitárias: ${it.safeSummary()}") }   // ideia 41
    runCatching { SentryTv.daily(app, now, DesempenhoTv.lentoParaSentry(app)) }.onFailure { Log.w(TAG, "defeitos ao Sentry: ${it.safeSummary()}") }   // opt-in à parte (Sentry)
    runCatching { SofyFleetTv.daily(app, now) }.onFailure { Log.w(TAG, "rede de Sofys: ${it.safeSummary()}") }   // B+, 27/11/2026
    runCatching { SofyRecipesTv.daily(app, now) }.onFailure { Log.w(TAG, "receitas: ${it.safeSummary()}") }   // rede de Sofys, passo 4 (sombra)
    runCatching { SofyNormsTv.daily(app, now) }.onFailure { Log.w(TAG, "padrões da casa: ${it.safeSummary()}") }   // plano D, passo 2
    SofyLessonsTv.scanExits(app)   // lições da caça: travou sem foco, processo que não subiu, auxiliar morto por memória
    SofyLessonsTv.scanBus(app)     // lições da caça: contador do PIN que volta para trás (#936)
    SofyLessonsTv.scanStores(app)   // lições da caça: lista guardada que pulou itens ao ler (#974/#975)
    FrameSpinWatch.medir(app)       // lição da caça: quadros pedidos sem desenhar, animação sem fim (#996)
}

/** A parte do autoexame que mexe no estado do ObserverTv. false = ainda não era hora. */
private fun ObserverTv.selfCheckLocked(ctx: Context, now: Long): Boolean = synchronized(this) {
    if (ClockAge.of(lastSelfCheck, now) < SELF_CHECK_GAP_MS) return false
    lastSelfCheck = now
    val app = ctx.applicationContext
    val p = app.getSharedPreferences(ObserverStore.PREFS, Context.MODE_PRIVATE)
    val found = SofySelfCheck.check(pulse(app, now))
    val before = p.getString("self_defects", "").orEmpty().split(',').filter { it.isNotEmpty() }.toSet()
    val nowSet = found.map { it.defect.name }.toSet()
    for (f in found) if (f.defect.name !in before) {
        ObserverStore.logShadow(app, "self_defect", "${f.defect.name}: ${f.why}")
        runCatching { Diario.anotar(app, "tv", "Sofy: defeito meu", f.why) }
        SofyBusTv.emit(app, SofyBus.Source.SOFY, "self_defect", ok = false, detail = f.defect.name.lowercase())
        Log.w(TAG, "autoexame: ${f.defect} ${f.why}")
    }
    for (d in before - nowSet) ObserverStore.logShadow(app, "self_ok", "$d: voltou a funcionar")
    p.edit().putString("self_defects", nowSet.joinToString(",")).apply()
    runCatching { versionGuard(app, p, now) }.onFailure { Log.w(TAG, "guarda da versão: ${it.safeSummary()}") }
    return true
}

/**
 * Guarda de cada versão (ideia 5, [SofyVersionGuard]): na troca de versão congela os números da anterior (quedas no
 * barramento, que guarda 7 dias); depois compara. Cada piora é contada uma vez por versão; a Ilha só ouve da HOME lenta.
 */
private fun ObserverTv.versionGuard(app: Context, p: android.content.SharedPreferences, now: Long) {
    val v = br.paulo.tvlauncher.BuildConfig.VERSION_CODE.toLong()
    val g = p.getString("version_guard", null)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: JSONObject()
    val ev = SofyBusTv.events(app)
    fun stats(ver: Long, since: Long, to: Long, open: Pair<Int?, Int>): SofyVersionGuard.Stats {
        val from = maxOf(since, to - SofyBus.KEEP_MS)
        val (c, d) = SofyVersionGuard.count(ev, from, to)
        return SofyVersionGuard.Stats(ver, (to - from) / 3_600_000.0, c, d, open.first, open.second)
    }
    val curV = g.optLong("v")
    if (curV != v) {
        if (curV != 0L) {
            val s = stats(curV, g.optLong("since"), now, null to 0)
            g.put("prev", JSONObject().put("v", s.version).put("hours", s.hours).put("crashes", s.crashes).put("drops", s.drops))
        }
        g.put("v", v).put("since", now).remove("told")
        p.edit().putString("version_guard", g.toString()).apply()
        return
    }
    val pv = g.optJSONObject("prev") ?: return
    val home = runCatching { DesempenhoTv.aberturasPorVersao(app) }.getOrNull()
    fun openOf(ver: Long): Pair<Int?, Int> = home?.firstOrNull { it.first == ver }?.second?.let { Desempenho.mediana(it) to it.size } ?: (null to 0)
    val prev = SofyVersionGuard.Stats(pv.optLong("v"), pv.optDouble("hours", 0.0), pv.optInt("crashes"), pv.optInt("drops"), openOf(pv.optLong("v")).first, openOf(pv.optLong("v")).second)
    val cur = stats(v, g.optLong("since"), now, openOf(v))
    val told = g.optText("told").split(',').filter { it.isNotEmpty() }.toMutableSet()
    for (w in SofyVersionGuard.compare(prev, cur)) {
        if (!told.add(w.what.name)) continue
        ObserverStore.logShadow(app, "version_worse", w.why)
        runCatching { Diario.anotar(app, "tv", "Sofy: a versão nova piorou", w.why) }
        SofyBusTv.emit(app, SofyBus.Source.SOFY, "version_worse", ok = false, detail = w.what.name.lowercase())
        if (w.what == SofyVersionGuard.What.HOME_SLOWER) {
            fun s(ms: Int?) = String.format(java.util.Locale.getDefault(), "%.1f", (ms ?: 0) / 1000.0)
            ObserverStore.enqueueNote(app, ObserverCore.sofyNote(ObserverCore.Kind.VERSION_SLOWER, now, ObserverCore.Step.SUGGESTS, listOf(s(cur.homeOpenMs), s(prev.homeOpenMs))))
        }
    }
    g.put("told", told.joinToString(","))
    g.put("last", JSONObject().put("prev_v", prev.version).put("prev_open_ms", prev.homeOpenMs ?: JSONObject.NULL).put("cur_open_ms", cur.homeOpenMs ?: JSONObject.NULL)
        .put("prev_crashes_day", if (prev.hours > 0) prev.crashes / (prev.hours / 24) else JSONObject.NULL)
        .put("cur_crashes_day", if (cur.hours > 0) cur.crashes / (cur.hours / 24) else JSONObject.NULL).put("cur_hours", cur.hours))
    p.edit().putString("version_guard", g.toString()).apply()
}

internal fun ObserverTv.selfCheckJson(ctx: Context): org.json.JSONObject {
    val now = System.currentTimeMillis()
    val pu = pulse(ctx.applicationContext, now)
    val arr = org.json.JSONArray()
    for (f in SofySelfCheck.check(pu)) arr.put(org.json.JSONObject().put("defect", f.defect.name).put("why", f.why))
    return org.json.JSONObject().put("defects", arr).put("up_min", (now - pu.upSince) / 60_000)
        .put("starts_tries", pu.startsTries).put("starts_last", pu.startsLastResult)
}
