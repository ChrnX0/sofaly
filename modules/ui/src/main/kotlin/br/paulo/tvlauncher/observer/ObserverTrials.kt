package br.paulo.tvlauncher.observer

import android.content.Context
import android.util.Log
import br.paulo.tvlauncher.ClockAge
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.TvOwner
import br.paulo.tvlauncher.family.Diario
import br.paulo.tvlauncher.player.OnDemandTv
import br.paulo.tvlauncher.resources.R

/*
 * A prova de congelamento do Observador (fase 3), fora de ObserverTv.kt (fase 5 da refatoração G, 09/12/2026, sem mudar
 * comportamento). O que era @Synchronized no objeto trava o mesmo ObserverTv com synchronized(this).
 */

/** Estado de um pacote: null = não existe nesta TV; true = instalado, visível e ligado; false = oculto ou congelado. */
internal fun ObserverTv.pkgOk(ctx: Context, pkg: String): Boolean? {
    @Suppress("DEPRECATION")
    val ai = try { ctx.packageManager.getApplicationInfo(pkg, android.content.pm.PackageManager.MATCH_UNINSTALLED_PACKAGES or android.content.pm.PackageManager.MATCH_DISABLED_COMPONENTS) }
        catch (_: Exception) { return null }
    if (ai.flags and android.content.pm.ApplicationInfo.FLAG_INSTALLED == 0) return null
    return ai.enabled && !TvOwner.isHidden(ctx, pkg)
}

/** As conferências de agora. A que não se aplica nesta TV (sem Cast, por exemplo) fica fora do mapa. */
fun ObserverTv.checks(ctx: Context): Map<ObserverTrial.Check, Boolean> {
    val pm = ctx.packageManager
    fun abre(i: android.content.Intent) = runCatching { pm.resolveActivity(i, 0) != null }.getOrDefault(false)
    val m = LinkedHashMap<ObserverTrial.Check, Boolean>()
    m[ObserverTrial.Check.VOICE] = abre(android.content.Intent(android.content.Intent.ACTION_ASSIST)) ||
        abre(android.content.Intent("android.speech.action.WEB_SEARCH"))
    pkgOk(ctx, "com.android.vending")?.let { v ->
        m[ObserverTrial.Check.PLAY_STORE] = v && (pm.getLeanbackLaunchIntentForPackage("com.android.vending") ?: pm.getLaunchIntentForPackage("com.android.vending")) != null
    }
    m[ObserverTrial.Check.SETTINGS] = abre(android.content.Intent(android.provider.Settings.ACTION_SETTINGS))
    pkgOk(ctx, "com.google.android.apps.mediashell")?.let { cast ->
        // O Cast precisa do setupwraith (credenciais de fábrica, 06/11/2026); onde ele não existe, não conta.
        m[ObserverTrial.Check.CAST] = cast && pkgOk(ctx, "com.google.android.tungsten.setupwraith") != false
    }
    val net = ObserverStore.blackBox.snapshot()[ObserverCore.Signal.INTERNET]
    if (net != null && ClockAge.of(net.at) <= ObserverCore.STALE_MS) m[ObserverTrial.Check.INTERNET] = net.value == 1L
    return m
}

/** O painel congelou [pkg]: guarda as conferências de antes. Chamar logo DEPOIS de congelar não serve: chamar antes. */
fun ObserverTv.beforeFreeze(ctx: Context): Map<ObserverTrial.Check, Boolean> = checks(ctx.applicationContext)

fun ObserverTv.startTrial(ctx: Context, pkg: String, before: Map<ObserverTrial.Check, Boolean>): Unit = synchronized(this) {
    val p = ctx.getSharedPreferences(ObserverStore.PREFS, Context.MODE_PRIVATE)
    val agora = System.currentTimeMillis()
    val lista = ObserverTrial.add(ObserverTrial.fromJson(p.getString("trials", null)), ObserverTrial.start(pkg, agora, before))
    val log = ObserverCore.appendLog(p.getString("log", null), ObserverCore.logEntry(agora, "trial_start", null, null, pkg, ObserverStore.blackBox.snapshot()), agora)
    p.edit().putString("trials", ObserverTrial.toJson(lista)).putString("log", log).apply()
    trialsPending = true
}

/** Na batida da rede (5 min): decide as provas vencidas. Desfaz o congelamento que quebrou algo que funcionava. */
fun ObserverTv.checkTrials(ctx: Context): Unit = synchronized(this) {
    val p = ctx.getSharedPreferences(ObserverStore.PREFS, Context.MODE_PRIVATE)
    val lista = ObserverTrial.fromJson(p.getString("trials", null))
    if (lista.isEmpty()) { trialsPending = false; return }
    val agora = System.currentTimeMillis()
    val agoraChecks by lazy { checks(ctx) }
    var log = p.getString("log", null)
    val restantes = ArrayList<ObserverTrial.Trial>()
    var avisarSofy = false
    for (t in lista) {
        if (ClockAge.of(t.at, agora) > ObserverTrial.EXPIRE_MS) continue
        // Alguém já descongelou à mão: a prova acabou.
        if (pkgOk(ctx, t.pkg) != false) continue
        when (val v = ObserverTrial.decide(t, agora, agoraChecks)) {
            ObserverTrial.Verdict.Wait -> restantes += t
            ObserverTrial.Verdict.Keep -> {
                runCatching { SofyLearnTv.record(ctx, SofyScore.Action.FREEZE_TRIAL, SofyScore.Outcome.HIT) }
                log = ObserverCore.appendLog(log, ObserverCore.logEntry(agora, "trial_kept", null, null, t.pkg, ObserverStore.blackBox.snapshot()), agora)
                runCatching { Diario.anotar(ctx, "tv", "Observer: ${t.pkg}", "congelado e conferido") }
            }
            is ObserverTrial.Verdict.Undo -> {
                TvOwner.hide(ctx, t.pkg, false)
                runCatching { OnDemandTv.forget(ctx, t.pkg) }   // quebrou algo: não volta a congelar sozinho depois de usado
                val voltou = pkgOk(ctx, t.pkg) == true
                // O Android recusou (shell fora do ar, DPM disse não): a prova fica para tentar na próxima batida (Codex, #335).
                if (!voltou) { restantes += t; Log.w(TAG, "prova: ${t.pkg} quebrou ${v.broke}; descongelar falhou, tenta de novo"); continue }
                runCatching { SofyLearnTv.record(ctx, SofyScore.Action.FREEZE_TRIAL, SofyScore.Outcome.UNDONE) }
                log = ObserverCore.appendLog(log, ObserverCore.logEntry(agora, "trial_undone", null, null, t.pkg, ObserverStore.blackBox.snapshot())
                    .put("broke", org.json.JSONArray(v.broke.map { it.name })).put("restored", voltou), agora)
                runCatching { Diario.anotar(ctx, "tv", "Observer: ${t.pkg}", "congelamento desfeito: parou ${v.broke.joinToString { it.name }}") }
                // Recado para a Sofy: ela agiu sozinha e desfez (ACTED_FELT). Nome e o que parou já no idioma da TV.
                runCatching {
                    val nome = runCatching { ctx.packageManager.getApplicationInfo(t.pkg, 0).loadLabel(ctx.packageManager).toString() }.getOrDefault(t.pkg)
                    val parou = v.broke.joinToString(", ") { checkLabel(ctx, it) }
                    p.edit().putString("notes", ObserverCore.enqueue(p.getString("notes", null), ObserverCore.freezeUndoneNote(agora, nome, parou, t.pkg), agora)).apply()
                    avisarSofy = true
                }
                Log.w(TAG, "prova: ${t.pkg} quebrou ${v.broke}; descongelado=$voltou")
            }
        }
    }
    p.edit().putString("trials", ObserverTrial.toJson(restantes)).putString("log", log).apply()
    trialsPending = restantes.isNotEmpty()
    if (avisarSofy) Fundo.rodar { runCatching { SofyTv.present(ctx) } }   // fora do lock do Observador
}

/** O nome da conferência no idioma da TV, para o recado da Sofy. */
internal fun ObserverTv.checkLabel(ctx: Context, c: ObserverTrial.Check): String = ctx.getString(when (c) {
    ObserverTrial.Check.VOICE -> R.string.observer_check_voice
    ObserverTrial.Check.PLAY_STORE -> R.string.observer_check_play_store
    ObserverTrial.Check.SETTINGS -> R.string.observer_check_settings
    ObserverTrial.Check.CAST -> R.string.observer_check_cast
    ObserverTrial.Check.INTERNET -> R.string.observer_check_internet
})
