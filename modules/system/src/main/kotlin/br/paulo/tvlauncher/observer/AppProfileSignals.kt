package br.paulo.tvlauncher.observer

import br.paulo.tvlauncher.logFailure
import android.content.Context
import br.paulo.tvlauncher.ClockAge
import br.paulo.tvlauncher.TvShell
import br.paulo.tvlauncher.player.OnDemandTv
import br.paulo.tvlauncher.privilege.ShellHealth
import org.json.JSONObject

// Leituras do sistema e placar da ficha viva dos apps (AppProfileTv.kt): travadas, internet parado e o desfecho das
// ações. Extensões do AppProfileTv (fase 5 da refatoração G), sem mudar comportamento. O que era @Synchronized no
// objeto usa synchronized(this): a mesma trava (o próprio AppProfileTv).

// ---------------------------------------------------------------- travadas por app (ideia 12)

private const val CRASHES_GAP_MS = 6 * 3_600_000L
private const val CRASHY_TELL_AGAIN_MS = 7 * 86_400_000L

/**
 * De 6 em 6 h, lê pelo shell as travadas e "não responde" que o Android guarda ("dropbox") e liga cada uma à ficha do
 * app. App que travou [AppProfile.CRASHY_COUNT] vezes na semana: a Sofy conta na Ilha (1 vez por semana por app),
 * dizendo se foi desde a versão nova dele. Sem shell, nada.
 */
internal fun AppProfileTv.withCrashes(ctx: Context, dev: android.content.SharedPreferences, s: AppProfile.State, now: Long): AppProfile.State? {
    if (ClockAge.of(dev.getLong("apps_crashes_at", 0L), now) < CRASHES_GAP_MS) return null
    if (!runCatching { ShellHealth.expected(ctx) }.getOrDefault(false)) return null
    dev.edit().putLong("apps_crashes_at", now).apply()
    val out = runCatching {
        TvShell.run(ctx, "dumpsys dropbox --print data_app_crash data_app_anr | grep -E '^[0-9]{4}-[0-9]{2}-[0-9]{2} |^Process:'", 20_000)
    }.logFailure("TvLauncher.AppProfile", "dropbox").getOrNull() ?: return null
    val fmt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US)
    val found = AppProfile.parseDropbox(out.lineSequence()) { d -> runCatching { fmt.parse(d)?.time }.getOrNull() }
    if (found.isEmpty()) return null
    val cards = HashMap(s.cards)
    for ((pkg, at, _) in found) cards[pkg]?.let { cards[pkg] = AppProfile.noteCrash(it, at) }
    val told = JSONObject(dev.getString("crashy_told", null) ?: "{}")
    for (c in cards.values) {
        val n = AppProfile.crashesWeek(c, now)
        if (n < AppProfile.CRASHY_COUNT || ClockAge.of(told.optLong(c.pkg), now) < CRASHY_TELL_AGAIN_MS) continue
        told.put(c.pkg, now)
        val nome = runCatching { ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(c.pkg, 0)).toString() }.getOrDefault(c.pkg)
        val kind = if (AppProfile.crashesSinceUpdate(c, now)) ObserverCore.Kind.APP_CRASHY_UPDATE else ObserverCore.Kind.APP_CRASHY
        ObserverStore.enqueueNote(ctx, ObserverCore.sofyNote(kind, now, ObserverCore.Step.SUGGESTS, listOf(nome, n.toString()), apps = listOf(c.pkg)))
        SofyBusTv.emit(ctx, SofyBus.Source.SOFY, "app_crashy", ok = false)
        ObserverStore.logShadow(ctx, "app_crashy", "${c.pkg} travou $n vezes em 7 dias${if (kind == ObserverCore.Kind.APP_CRASHY_UPDATE) ", desde a versão nova" else ""}")
    }
    dev.edit().putString("crashy_told", told.toString()).apply()
    return s.copy(cards = cards)
}

// ---------------------------------------------------------------- internet parado (ideia 13)

/**
 * Uma vez por dia: quanto cada app gastou de internet nas últimas 24 h em SEGUNDO PLANO (NetworkStatsManager, estado
 * "default" = fora da frente). Vai para a ficha (média que esquece devagar); a dica aparece com 3 dias acima de 300 MB.
 * Só conta quando o Android desta TV separa frente e fundo (algumas versões só dão o total).
 */
internal fun AppProfileTv.withBackground(ctx: Context, dev: android.content.SharedPreferences, s: AppProfile.State, now: Long): AppProfile.State? {
    if (ClockAge.of(dev.getLong("apps_bg_at", 0L), now) < TIPS_GAP_MS) return null
    dev.edit().putLong("apps_bg_at", now).apply()
    val nsm = ctx.getSystemService(android.app.usage.NetworkStatsManager::class.java) ?: return null
    val bytes = HashMap<Int, Long>()
    var split = false
    for (tipo in intArrayOf(android.net.ConnectivityManager.TYPE_WIFI, android.net.ConnectivityManager.TYPE_ETHERNET)) {
        val st = runCatching { nsm.querySummary(tipo, null, now - 86_400_000L, now) }.logFailure("TvLauncher.AppProfile", "rede").getOrNull() ?: continue
        val b = android.app.usage.NetworkStats.Bucket()
        st.use { while (it.hasNextBucket()) {
            it.getNextBucket(b)
            if (b.state == android.app.usage.NetworkStats.Bucket.STATE_FOREGROUND) split = true
            if (b.state == android.app.usage.NetworkStats.Bucket.STATE_DEFAULT) bytes[b.uid] = (bytes[b.uid] ?: 0L) + b.rxBytes + b.txBytes
        } }
    }
    if (!split) return null   // sem separar frente e fundo, "parado" seria o total: não anota
    val pm = ctx.packageManager
    val cards = HashMap(s.cards)
    for ((uid, b) in bytes) {
        val pkgs = pm.getPackagesForUid(uid) ?: continue
        if (pkgs.size != 1) continue   // uid compartilhado: não dá para dizer de quem é
        cards[pkgs[0]]?.let { cards[pkgs[0]] = AppProfile.noteBackground(it, b / 1_048_576.0) }
    }
    // Apps com ficha sem nenhum byte em fundo também contam (0 MB naquele dia).
    for ((pkg, c) in HashMap(cards)) {
        val uid = runCatching { pm.getPackageUid(pkg, 0) }.getOrNull() ?: continue
        if (uid !in bytes) cards[pkg] = AppProfile.noteBackground(c, 0.0)
    }
    return s.copy(cards = cards)
}

// ---------------------------------------------------------------- placar das ações da ficha (ideia 34)

/** Ações à espera do desfecho, por tipo: "pacote|quando[|prazo]" (no registro "observer": são desta TV). */
internal fun AppProfileTv.addPending(ctx: Context, kind: String, entry: String) = synchronized(this) {
    val p = ctx.getSharedPreferences(ObserverStore.PREFS, Context.MODE_PRIVATE)
    val l = p.getString("score_pending_$kind", "").orEmpty().split(';').filter { it.isNotBlank() } + entry
    p.edit().putString("score_pending_$kind", l.takeLast(20).joinToString(";")).apply()
}

private const val ON_DEMAND_CHECK_MS = 14 * 86_400_000L
private const val RECOMPILE_GIVE_UP_MS = 21 * 86_400_000L

/**
 * O desfecho de cada ação da ficha, medido pela própria TV:
 *  - recompilar: a mediana nova (3+ aberturas) caiu 10% = acertou; subiu 10% = piorou; senão não fez diferença;
 *  - abrir quente: o app abriu entre a preparação e 1 h depois da hora firme;
 *  - sob demanda: 14 dias depois, ainda sob demanda = acertou; a pessoa tirou = desfez.
 */
internal fun AppProfileTv.scoreOutcomes(ctx: Context, dev: android.content.SharedPreferences, s: AppProfile.State, now: Long) {
    synchronized(this) {
        fun each(kind: String, decide: (List<String>) -> SofyScore.Outcome?) {
            val l = dev.getString("score_pending_$kind", "").orEmpty().split(';').filter { it.isNotBlank() }
            if (l.isEmpty()) return
            val fica = l.filter { e ->
                val o = runCatching { decide(e.split('|')) }.getOrNull()
                if (o != null) SofyLearnTv.record(ctx, when (kind) { "recompile" -> SofyScore.Action.RECOMPILE; "prewarm" -> SofyScore.Action.PREWARM
                    else -> SofyScore.Action.ON_DEMAND }, o)
                o == null && ClockAge.of(e.split('|').getOrNull(1)?.toLongOrNull() ?: 0L, now) < RECOMPILE_GIVE_UP_MS
            }
            dev.edit().putString("score_pending_$kind", fica.joinToString(";")).apply()
        }
        each("recompile") { (pkg, at) ->
            val c = s.cards[pkg]
            val d = c?.let { AppProfile.startChange(it) }
            if (c == null || c.compiledAt != at.toLong() || d == null) null
            else if (d <= -c.startsBefore / 10) SofyScore.Outcome.HIT
            else if (d >= c.startsBefore / 10) SofyScore.Outcome.UNDONE
            else SofyScore.Outcome.MISS
        }
        each("prewarm") { (pkg, at, prazo) ->
            val lastOpen = s.cards[pkg]?.lastOpen ?: 0L
            when {
                lastOpen in at.toLong()..prazo.toLong() -> SofyScore.Outcome.HIT
                now > prazo.toLong() -> SofyScore.Outcome.MISS
                else -> null
            }
        }
        val sobDemanda = runCatching { OnDemandTv.entries(ctx).map { it.pkg }.toSet() }.logFailure("TvLauncher.AppProfile", "sobDemanda").getOrNull() ?: return
        each("on_demand") { (pkg, at) ->
            when {
                pkg !in sobDemanda -> SofyScore.Outcome.UNDONE
                ClockAge.of(at.toLong(), now) >= ON_DEMAND_CHECK_MS -> SofyScore.Outcome.HIT
                else -> null
            }
        }
    }
}
