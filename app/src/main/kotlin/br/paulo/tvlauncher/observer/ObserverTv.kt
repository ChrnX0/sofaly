package br.paulo.tvlauncher.observer

import br.paulo.tvlauncher.TvShell
import br.paulo.tvlauncher.TvOwner
import android.app.ActivityManager
import android.content.Context
import android.os.SystemClock
import android.util.Log
import br.paulo.tvlauncher.ComunidadeApps
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.Rotinas
import br.paulo.tvlauncher.family.Diario
import br.paulo.tvlauncher.player.OnDemand
import br.paulo.tvlauncher.player.OnDemandTv
import br.paulo.tvlauncher.network.HistoricoRede
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean

/**
 * A parte do Android do Observador (regras e formatos em ObserverCore). Fase 1: observa e registra, não age.
 *
 * Quem publica (nenhum relógio novo; o Observador anda na batida de quem já existe):
 *  - HistoricoRede, a cada amostra (5 min, 30 s durante queda): internet, latência, Wi-Fi, e aproveita a mesma batida
 *    para ler memória livre e disco ([fromNetworkSample]);
 *  - LauncherApp.onTrimMemory: o nível de aperto de memória;
 *  - DesempenhoTv: a fração de quadros lentos da HOME a cada rodada.
 *
 * O juiz roda numa thread do Fundo depois de cada publicação (no máximo uma por vez, [MIN_JUDGE_GAP_MS] entre elas).
 * Só o que MUDA (apareceu/sumiu) vai ao registro "observer", ao Diário da TV e à fila de recados.
 * Só no processo principal ([start]); no ":player" e nos outros, publicar não faz nada.
 * Prefs "observer": fora do backup (BackupCompleto.FORA_DE_PROPOSITO), porque o estado de uma TV não diz nada sobre outra.
 * adb: `EXTRAS --es o observer`; MCP: ferramenta `observer` ([reportJson]).
 */
object ObserverTv {
    private const val TAG = "TvLauncher.Observer"
    internal const val PREFS = "observer"
    private const val MIN_JUDGE_GAP_MS = 10_000L

    val blackBox = ObserverCore.BlackBox()
    @Volatile private var app: Context? = null
    @Volatile private var lastJudge = 0L
    private val judging = AtomicBoolean(false)
    private val active = LinkedHashSet<ObserverCore.Kind>()

    /** LauncherApp, só no processo principal. Idempotente. */
    fun start(ctx: Context) {
        if (app != null) return
        val a = ctx.applicationContext
        app = a
        Fundo.rodar("observer-boot") { runCatching { checkBoot(a) }.onFailure { Log.w(TAG, "boot: $it") } }
    }

    /**
     * Uma vez por processo: se o contador de boots do Android mudou desde a última vez, a TV ligou de novo. Vai ao
     * registro como "boot", com o motivo e quanto tempo ficou sem sinal ([ObserverCore.bootWhy]).
     */
    private fun checkBoot(ctx: Context) {
        val count = android.provider.Settings.Global.getInt(ctx.contentResolver, android.provider.Settings.Global.BOOT_COUNT, -1)
        if (count < 0) return
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (p.getInt("boot_count", -1) == count) return
        val agora = System.currentTimeMillis()
        val bootAt = agora - SystemClock.elapsedRealtime()
        // Motivo guardado pelo Android ("reboot,deviceowner", "kernel_panic", ...). O SELinux pode negar a leitura: fica vazio.
        val motivo = runCatching {
            Class.forName("android.os.SystemProperties").getMethod("get", String::class.java).invoke(null, "sys.boot.reason") as? String
        }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }
            // 21/11/2026: na Sala o app lê vazio, e o shell (uid 2000) lê "reboot,deviceowner". Logo após ligar o shell
            // pode demorar a conectar: espera até 1 min (este caminho já roda fora da tela).
            ?: runCatching { TvShell.run(ctx, "getprop sys.boot.reason", 60_000) }.getOrNull()
                ?.lineSequence()?.map { it.trim() }?.firstOrNull { it.isNotEmpty() }
        val reparo = ctx.getSharedPreferences(HistoricoRede.PREFS_REPARO, Context.MODE_PRIVATE).getLong("reinicio", 0L)
        val why = ObserverCore.bootWhy(motivo, p.getLong("alive_at", 0L), bootAt, reparo)
        synchronized(this) {
            val log = ObserverCore.appendLog(p.getString("log", null), ObserverCore.logEntry(bootAt, "boot", null, null, why, emptyMap()), agora)
            p.edit().putString("log", log).putInt("boot_count", count).apply()
        }
        runCatching { Diario.anotar(ctx, "tv", "Observer: boot", why) }
        // Quem reiniciou foi o reparo do Wi-Fi: a Sofy conta (de madrugada, no resumo da manhã).
        if (reparo > 0 && bootAt - reparo in 0..ObserverCore.WIFI_REPAIR_WINDOW_MS) {
            val fora = ctx.getSharedPreferences(HistoricoRede.PREFS_REPARO, Context.MODE_PRIVATE).getLong("reinicio_min", 0L)
            runCatching { acted(ctx, ObserverCore.Kind.TV_RESTARTED, fora, why) }
        }
        Log.i(TAG, why)
    }

    /** Um sensor manda um valor. Barato (vale chamar da thread de quadros): só guarda e, se der, agenda o juiz. */
    fun publish(signal: ObserverCore.Signal, value: Long) {
        val a = app ?: return
        blackBox.put(signal, value, System.currentTimeMillis())
        val agora = SystemClock.elapsedRealtime()
        if (agora - lastJudge < MIN_JUDGE_GAP_MS || !judging.compareAndSet(false, true)) return
        lastJudge = agora
        Fundo.rodar("observer-judge") {
            try { judgeNow(a) } catch (e: Throwable) { Log.w(TAG, "juiz: $e") } finally { judging.set(false) }
        }
    }

    /** Chamado pelo HistoricoRede depois de cada amostra (na thread dele). */
    fun fromNetworkSample(ctx: Context, internet: Boolean, latMs: Int, dbm: Int) {
        if (app == null) return
        val agora = System.currentTimeMillis()
        blackBox.put(ObserverCore.Signal.INTERNET, if (internet) 1 else 0, agora)
        if (internet && latMs >= 0) blackBox.put(ObserverCore.Signal.LATENCY_MS, latMs.toLong(), agora)
        blackBox.put(ObserverCore.Signal.WIFI_DBM, dbm.toLong(), agora)
        runCatching {
            val mi = ActivityManager.MemoryInfo()
            ctx.getSystemService(ActivityManager::class.java).getMemoryInfo(mi)
            blackBox.put(ObserverCore.Signal.MEMORY_AVAILABLE_MB, mi.availMem / 1_048_576, agora)
        }
        runCatching { blackBox.put(ObserverCore.Signal.DISK_FREE_MB, ctx.filesDir.usableSpace / 1_048_576, agora) }
        runCatching { learnHabit(ctx, agora) }
        // A última batida antes de cair: o "boot" seguinte diz quanto tempo a TV ficou fora ([checkBoot]).
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong("alive_at", agora).apply()
        runCatching { OnDemandTv.tick(ctx) }   // sob demanda: congela de novo o que ficou aberto (cinto do onWindow)
        runCatching { GoogleHomeTrimTv.tick(ctx) }   // launcher do Google parado em segundo plano: devolve a memória
        Fundo.rodar("app-profile") { runCatching { AppProfileTv.tick(ctx) }.onFailure { Log.w(TAG, "ficha dos apps: $it") } }
        Fundo.rodar("sofy-self-check") { runCatching { selfCheck(ctx) }.onFailure { Log.w(TAG, "autoexame: $it") } }
        runCatching { trackDrop(ctx, internet, dbm, agora) }
        Fundo.rodar("controller-battery") { runCatching { ControllerBatteryTv.tick(ctx) }.onFailure { Log.w(TAG, "pilha: $it") } }
        if (trialsPending) Fundo.rodar("observer-trials") { runCatching { checkTrials(ctx) }.onFailure { Log.w(TAG, "provas: $it") } }
        // O último put passa pelo publish para acordar o juiz uma vez só por amostra.
        publish(ObserverCore.Signal.INTERNET, if (internet) 1 else 0)
    }

    @Volatile private var activeLoaded = false

    @Synchronized private fun judgeNow(ctx: Context) {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        // O que estava aberto antes de o processo reiniciar continua aberto: sem isso, cada reinício "reapareceria" tudo.
        if (!activeLoaded) {
            activeLoaded = true
            p.getString("active", "").orEmpty().split(',').mapNotNull { n -> ObserverCore.Kind.entries.firstOrNull { it.name == n } }.forEach { active.add(it) }
        }
        val agora = System.currentTimeMillis()
        val snap = blackBox.snapshot()
        val (hw, hd) = hours(agora)
        val base = baseline(p)
        // Julga ANTES de aprender: a leitura de agora não pode puxar a base na própria direção e se esconder (Codex, #329).
        val findings = ObserverCore.judge(snap, agora, base, hw, hd)
        learn(p, base, snap, hw, hd, agora)
        val raw = ObserverCore.diff(active.toList(), findings)
        val change = raw.copy(cleared = ObserverCore.confirmedCleared(raw.cleared, snap, agora))
        val pico = pico(ctx)
        // Placar do pico (ideias 34 e 37): o achado durou ou era barulho? Roda a cada batida, mesmo sem mudança.
        var notes = p.getString("notes", null)
        val notesAntes = notes
        runCatching { notes = picoFollow(ctx, p, pico, agora, change.cleared, findings, snap, notes) }.onFailure { Log.w(TAG, "pico: $it") }
        if (notes != notesAntes) p.edit().putString("notes", notes).apply()
        runCatching { SofyHouseTv.onJudge(ctx, snap, agora) }.onFailure { Log.w(TAG, "casa: $it") }   // ideia 28: jogo na nuvem
        if (change.appeared.isEmpty() && change.cleared.isEmpty()) return
        var log = p.getString("log", null)
        val picoDecide = SofyLearnTv.picoReady(ctx)
        val pending = picoPending(p)
        val use = habit(ctx).hour(hd)?.use ?: 0.0
        for (f in change.appeared) {
            // Pico em sombra (fase 2): a nota de "vale avisar?" vai ao registro; quem decide ainda é a regra (severidade ≥ WARNING).
            val vezes = ObserverCore.readLog(log, agora).let { a ->
                (0 until a.length()).count { i -> a.getJSONObject(i).let { it.optString("event") == "appeared" && it.optString("kind") == f.kind.name && agora - it.optLong("at") < 86_400_000L } }
            }
            val x = ObserverCore.tellingFeatures(f, snap, base, hw, hd, use, 0.0, vezes)
            val nota = pico.score(ObserverPico.Task.WORTH_TELLING, x)
            val entry = ObserverCore.logEntry(agora, "appeared", f.kind, f.severity, f.why, snap).put("pico_tell", Math.round(nota * 100) / 100.0)
            // O porquê da nota (revisão 30/11/2026, item 57): as 3 medidas que mais empurraram, peso × valor.
            runCatching { entry.put("pico_why", JSONObject().apply { pico.explain(ObserverPico.Task.WORTH_TELLING, x).take(3).forEach { (k, v) -> put(k, Math.round(v * 100) / 100.0) } }) }
            // HOME lenta com causa (ideia 6): o que estava acontecendo na hora, para o episódio virar conserto.
            if (f.kind == ObserverCore.Kind.SLOW_HOME || f.kind == ObserverCore.Kind.UNUSUAL_FRAMES) runCatching { entry.put("context", slowContext(ctx, agora)) }
            log = ObserverCore.appendLog(log, entry, agora)
            runCatching { SofyBusTv.emit(ctx, SofyBus.Source.SOFY, "found_${f.kind.name.lowercase()}", ok = false) }
            // Ideia 37: com o critério escrito cumprido, o pico decide os avisos pequenos (WARNING): nota baixa = espera
            // [SofyScore.TELL_REAL_MS] para ver se dura; durou, o recado sai mesmo assim (picoFollow). Grave nunca espera.
            val segura = picoDecide && f.severity == ObserverCore.Severity.WARNING && nota < 0.5
            if (segura) entry.put("pico_held", true)
            if (f.severity >= ObserverCore.Severity.WARNING && !segura) notes = ObserverCore.enqueue(notes, ObserverCore.noteFor(f, agora, ObserverCore.argsFor(f.kind, snap)), agora)
            pending.put(f.kind.name, JSONObject().put("at", agora).put("s", nota).put("held", segura).put("x", org.json.JSONArray(x.toList())))
            runCatching { Diario.anotar(ctx, "tv", "Observer: ${f.kind.name}", f.why) }
            active.add(f.kind)
        }
        for (k in change.cleared) {
            log = ObserverCore.appendLog(log, ObserverCore.logEntry(agora, "cleared", k, null, "voltou ao normal", snap), agora)
            runCatching { Diario.anotar(ctx, "tv", "Observer: ${k.name}", "voltou ao normal") }
            runCatching { SofyBusTv.emit(ctx, SofyBus.Source.SOFY, "cleared_${k.name.lowercase()}") }
            active.remove(k)
        }
        if (change.cleared.isNotEmpty()) notes = ObserverCore.dropCleared(notes, change.cleared, agora)   // o recado não fica mentindo
        p.edit().putString("log", log).putString("notes", notes).putString("active", active.joinToString(",") { it.name })
            .putString("pico_pending", pending.toString()).apply()
        Log.i(TAG, "apareceu=${change.appeared.map { it.kind }} sumiu=${change.cleared}")
        // A Sofy (rosto e voz) olha a fila: só o que a regra dela manda mostrar agora aparece (SofyTv/SofyPolicy).
        if (change.appeared.isNotEmpty()) Fundo.rodar { runCatching { SofyTv.present(ctx) } }   // fora do lock do Observador
    }

    // ---------------------------------------------------------------- linha de base (fase 2)

    @Volatile private var base: ObserverBaseline? = null
    private val lastLearned = HashMap<ObserverCore.Signal, Long>()
    private var lastBaseSave = 0L
    /** Uma leitura por sinal a cada 4,5 min no máximo: durante uma queda a rede amostra a cada 30 s e pesaria demais. */
    private const val LEARN_GAP_MS = 270_000L
    private const val BASE_SAVE_GAP_MS = 30 * 60_000L

    /** Hora da semana (0 = domingo 0h) e hora do dia, no fuso da TV. */
    fun hours(at: Long): Pair<Int, Int> {
        val c = java.util.Calendar.getInstance().apply { timeInMillis = at }
        val h = c.get(java.util.Calendar.HOUR_OF_DAY)
        return ((c.get(java.util.Calendar.DAY_OF_WEEK) - 1) * 24 + h) to h
    }

    private fun baseline(p: android.content.SharedPreferences): ObserverBaseline =
        base ?: ObserverBaseline.fromJson(p.getString("baseline", null)?.let { runCatching { org.json.JSONObject(it) }.getOrNull() })
            .also { base = it }

    private fun learn(p: android.content.SharedPreferences, b: ObserverBaseline, snap: Map<ObserverCore.Signal, ObserverCore.Reading>, hw: Int, hd: Int, agora: Long) {
        var learned = false
        for (s in ObserverBaseline.LEARNED) {
            val r = snap[s] ?: continue
            if (agora - r.at > ObserverCore.STALE_MS || r.at - (lastLearned[s] ?: 0L) < LEARN_GAP_MS) continue
            if (s == ObserverCore.Signal.WIFI_DBM && r.value !in -126L..-1L) continue   // sem Wi-Fi (cabo): não é um sinal
            b.learn(s, r.value, hw, hd)
            lastLearned[s] = r.at
            learned = true
        }
        if (learned && agora - lastBaseSave > BASE_SAVE_GAP_MS) {
            lastBaseSave = agora
            p.edit().putString("baseline", b.toJson().toString()).apply()
        }
    }

    // ---------------------------------------------------------------- pico (fase 2c, sombra)

    @Volatile private var pico: ObserverPico? = null

    private fun pico(ctx: Context): ObserverPico = pico ?: ObserverPico.fromJson(
        learning(ctx).getString("pico", null)?.let { runCatching { org.json.JSONObject(it) }.getOrNull() }).also { pico = it }

    /** Achados à espera do desfecho: tipo → quando apareceu, a nota do pico, as medidas e se o recado foi segurado. */
    private fun picoPending(p: android.content.SharedPreferences): JSONObject =
        p.getString("pico_pending", null)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: JSONObject()

    /**
     * O desfecho de cada achado (ideia 34): durou [SofyScore.TELL_REAL_MS] = valia avisar; sumiu em menos de
     * [SofyScore.TELL_NOISE_MS] = barulho. O pico aprende com isso (até aqui ele dava nota e nunca aprendia), o placar anota
     * se ele acertou, e o recado segurado pelo pico (ideia 37) sai agora se o achado durou. Devolve os recados.
     */
    private fun picoFollow(ctx: Context, p: android.content.SharedPreferences, pico: ObserverPico, agora: Long, cleared: List<ObserverCore.Kind>,
                           findings: List<ObserverCore.Finding>, snap: Map<ObserverCore.Signal, ObserverCore.Reading>, notesIn: String?): String? {
        val pend = picoPending(p)
        if (pend.length() == 0) return notesIn
        var notes = notesIn
        var aprendeu = false
        for (k in pend.keys().asSequence().toList()) {
            val e = pend.optJSONObject(k)
            val kind = ObserverCore.Kind.entries.firstOrNull { it.name == k }
            val xa = e?.optJSONArray("x")
            if (e == null || kind == null || xa == null) { pend.remove(k); continue }
            val open = kind in active
            if (!open && kind !in cleared) { pend.remove(k); continue }   // sumiu sem passar pelo "voltou ao normal" (processo reiniciou)
            val label = SofyScore.tellLabel(agora - e.optLong("at"), open) ?: continue
            val x = DoubleArray(xa.length()) { xa.optDouble(it) }
            val s = e.optDouble("s", 0.5)
            runCatching { pico.learn(ObserverPico.Task.WORTH_TELLING, x, label); aprendeu = true }
            SofyLearnTv.record(ctx, SofyScore.Action.TELL, if (label) SofyScore.Outcome.HIT else SofyScore.Outcome.MISS, (s >= 0.5) == label, kind.name)
            if (label && e.optBoolean("held")) findings.firstOrNull { it.kind == kind }?.let { f ->
                notes = ObserverCore.enqueue(notes, ObserverCore.noteFor(f, agora, ObserverCore.argsFor(f.kind, snap)), agora)
                logShadow(ctx, "pico_released", "${kind.name} durou ${(agora - e.optLong("at")) / 60_000} min: o recado segurado saiu")
            }
            pend.remove(k)
        }
        p.edit().putString("pico_pending", pend.toString()).apply()
        if (aprendeu) learning(ctx).edit().putString("pico", pico.toJson().toString()).apply()
        return notes
    }

    // ---------------------------------------------------------------- o que a Sofy aprende da casa (24/11/2026)

    /**
     * Por quê: o Paulo (24/11/2026) quer que o que a Sofy aprende das pessoas viaje no backup automático; antes o hábito
     * morava em "observer", que fica fora do backup de propósito (leituras e recados são DESTA TV). Para quê: TV restaurada
     * ou trocada não recomeça do zero. Como: o que é da casa (hábito de uso por hora, o pico) mora em "sofy_learning", que
     * vai no [br.paulo.tvlauncher.backup.BackupCompleto]; o que é do aparelho (linha de base do hardware, registro, recados,
     * provas) continua em "observer". Na primeira leitura, o hábito antigo muda de casa uma vez.
     */
    @Volatile private var learningMoved = false

    @Synchronized fun learning(ctx: Context): android.content.SharedPreferences {
        val app = ctx.applicationContext
        val l = app.getSharedPreferences("sofy_learning", Context.MODE_PRIVATE)
        if (!learningMoved) {
            learningMoved = true
            val old = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val e = l.edit(); val o = old.edit(); var moved = false
            for (k in LEARNING_KEYS) old.getString(k, null)?.let { v -> if (!l.contains(k)) e.putString(k, v); o.remove(k); moved = true }
            if (moved) { e.commit(); o.apply() }
        }
        return l
    }

    private val LEARNING_KEYS = listOf("habit", "pico")

    /**
     * A Sofy agiu sozinha fora do juiz (o reparo do Wi-Fi do HistoricoRede): vai ao registro como "acted", ao Diário e à
     * fila de recados, e a Sofy decide onde contar ([SofyTv.present]: na hora, na Ilha ou no resumo da manhã).
     */
    fun acted(ctx: Context, kind: ObserverCore.Kind, minutes: Long, why: String) {
        val app = ctx.applicationContext
        val agora = System.currentTimeMillis()
        synchronized(this) {
            val p = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val log = ObserverCore.appendLog(p.getString("log", null), ObserverCore.logEntry(agora, "acted", kind, ObserverCore.Severity.WARNING, why, blackBox.snapshot()), agora)
            val notes = ObserverCore.enqueue(p.getString("notes", null), ObserverCore.actedNote(kind, agora, minutes), agora)
            p.edit().putString("log", log).putString("notes", notes).commit()   // commit: o próximo passo pode ser reiniciar
        }
        runCatching { Diario.anotar(app, "tv", "Sofy: ${kind.name}", why) }
        SofyBusTv.emit(app, SofyBus.Source.SOFY, "acted_${kind.name.lowercase()}", detail = "$minutes min")
        Fundo.rodar { runCatching { SofyTv.present(app) } }
    }

    /** A manutenção da madrugada (e a sonda) não rodou nesta noite: fica no registro e no Diário, com o porquê. */
    fun nightSkipped(ctx: Context, why: String) {
        logShadow(ctx, "night_skipped", why)
        SofyBusTv.emit(ctx, SofyBus.Source.SOFY, "night_skipped", ok = false)
        runCatching { Diario.anotar(ctx.applicationContext, "tv", "Sofy: noite pulada", why) }
    }

    /** Uma linha de SOMBRA no registro (o que a Sofy faria, sem fazer): ex. "app_tip" da ficha viva dos apps. */
    @Synchronized fun logShadow(ctx: Context, event: String, why: String) {
        val p = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val agora = System.currentTimeMillis()
        p.edit().putString("log", ObserverCore.appendLog(p.getString("log", null), ObserverCore.logEntry(agora, event, null, null, why, emptyMap()), agora)).apply()
    }

    // ---------------------------------------------------------------- hábito e sonda noturna (fase 2b)

    @Volatile private var habit: ObserverHabit? = null
    @Volatile private var lastHabitAt = 0L
    @Volatile private var lastHabitSave = 0L

    private fun habit(ctx: Context): ObserverHabit = habit ?: ObserverHabit.fromJson(
        learning(ctx).getString("habit", null)?.let { runCatching { org.json.JSONObject(it) }.getOrNull() })
        .also { habit = it }

    /** "O que a Sofy sabe" (Brainstorm item 28): quantas horas do dia ela já conhece e quantos sinais de rede têm o normal. */
    fun knownUseHours(ctx: Context): Int = runCatching { habit(ctx.applicationContext).let { h -> (0..23).count { h.hour(it) != null } } }.getOrDefault(0)
    fun knownNetworkSignals(ctx: Context): Int = runCatching {
        val p = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        baseline(p).toJson().keys().asSequence().count { it != "v" }
    }.getOrDefault(0)

    /** Esquecer: a memória e a cópia gravada somem juntas (a próxima amostra recomeça do zero). */
    @Synchronized fun forgetUseHours(ctx: Context) {
        habit = null; lastHabitSave = 0L
        learning(ctx.applicationContext).edit().remove("habit").apply()
    }
    @Synchronized fun forgetNetworkNormal(ctx: Context) {
        base = null
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove("baseline").apply()
    }

    /** Em uso = tela acesa e controle tocado há menos de 1 h (TV esquecida ligada na madrugada não conta como hábito). */
    @Synchronized private fun learnHabit(ctx: Context, agora: Long) {
        if (agora - lastHabitAt < LEARN_GAP_MS) return
        lastHabitAt = agora
        val inUse = ctx.getSystemService(android.os.PowerManager::class.java)?.isInteractive == true && Rotinas.minutosSemTecla() < 60
        val h = habit(ctx)
        h.learn(hours(agora).second, inUse)
        runCatching { SofyHabitsTv.sampleVolume(ctx, inUse, hours(agora).second) }   // ideia 16: o volume de cada hora, por pessoa
        if (agora - lastHabitSave > BASE_SAVE_GAP_MS) {
            lastHabitSave = agora
            learning(ctx).edit().putString("habit", h.toJson().toString()).apply()
        }
    }

    /** Hora em que a manutenção da madrugada (e a sonda) começa: a mais quieta desta casa, ou 4h sem dados. */
    fun quietStart(ctx: Context): Int = habit(ctx.applicationContext).quietStart()

    /**
     * A sonda da madrugada (ManutencaoNoturna, depois dos passos dela): uma fotografia de todos os sinais com a casa
     * parada, no registro como "night", e a linha de base e o hábito gravados. O relatório da manhã compara noite a noite.
     */
    fun nightProbe(ctx: Context) {
        val app = ctx.applicationContext
        val agora = System.currentTimeMillis()
        val p = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        runCatching {
            val mi = android.app.ActivityManager.MemoryInfo()
            app.getSystemService(android.app.ActivityManager::class.java).getMemoryInfo(mi)
            blackBox.put(ObserverCore.Signal.MEMORY_AVAILABLE_MB, mi.availMem / 1_048_576, agora)
        }
        runCatching { blackBox.put(ObserverCore.Signal.DISK_FREE_MB, app.filesDir.usableSpace / 1_048_576, agora) }
        val snap = blackBox.snapshot().filterValues { agora - it.at <= ObserverCore.STALE_MS }
        val usable = ObserverMorning.usableNight(snap)
        synchronized(this) {
            val why = "${quietStart(app)}h" + if (usable) "" else "; sem internet: fora da comparação"
            val log = ObserverCore.appendLog(p.getString("log", null),
                ObserverCore.logEntry(agora, "night", null, null, why, snap), agora)
            val e = p.edit().putString("log", log)
            if (usable) e.putString("nights", ObserverMorning.appendNight(p.getString("nights", null), ObserverMorning.nightOf(agora, snap)))
            base?.let { e.putString("baseline", it.toJson().toString()) }
            e.apply()
            habit?.let { learning(app).edit().putString("habit", it.toJson().toString()).apply() }
        }
        Log.i(TAG, "sonda da madrugada: ${snap.mapValues { it.value.value }}")
    }

    /** O relatório da manhã (fase 2d): a noite de hoje contra a mediana das anteriores, e os achados das últimas 24 h. */
    fun morning(ctx: Context): ObserverMorning.Report {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val agora = System.currentTimeMillis()
        return ObserverMorning.report(ObserverMorning.readNights(p.getString("nights", null)),
            ObserverCore.readLog(p.getString("log", null), agora), agora)
    }

    /** Inventário dos pacotes contra as fichas (vigia de pacotes, parte 1). Lê o PackageManager: fora da thread da tela. */
    fun packages(ctx: Context): ObserverPackages.Inventory {
        val pm = ctx.packageManager
        @Suppress("DEPRECATION")
        // MATCH_UNINSTALLED_PACKAGES: app oculto pelo Device Owner (congelado por nós, inclusive sob demanda) some da lista
        // comum. Visto na Sala 20/11 15:45Z: 133 pacotes viraram 131 depois de congelar dois. Desinstalado de verdade
        // (sem FLAG_INSTALLED) fica fora; oculto conta como congelado.
        val apps = pm.getInstalledApplications(android.content.pm.PackageManager.MATCH_DISABLED_COMPONENTS or
            android.content.pm.PackageManager.MATCH_UNINSTALLED_PACKAGES)
            .filter { it.flags and android.content.pm.ApplicationInfo.FLAG_INSTALLED != 0 }
        val lista = apps.map { a ->
            ObserverPackages.Pkg(a.packageName, (a.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0,
                !a.enabled || TvOwner.isHidden(ctx, a.packageName))
        }
        val fichas = runCatching { org.json.JSONObject(ComunidadeApps.fichasJuntas(ctx)) }.getOrDefault(org.json.JSONObject())
        // Versão da Play: sem QUERY_ALL_PACKAGES o Android filtra a lista; o inventário diz que está incompleto.
        val completo = ctx.checkSelfPermission(android.Manifest.permission.QUERY_ALL_PACKAGES) == android.content.pm.PackageManager.PERMISSION_GRANTED
        return ObserverPackages.inventory(lista, fichas, completo)
    }

    // ---------------------------------------------------------------- prova de congelamento (fase 3)

    @Volatile private var trialsPending = true   // até a 1ª leitura das prefs: pode haver prova de antes do reinício

    /** Estado de um pacote: null = não existe nesta TV; true = instalado, visível e ligado; false = oculto ou congelado. */
    private fun pkgOk(ctx: Context, pkg: String): Boolean? {
        @Suppress("DEPRECATION")
        val ai = try { ctx.packageManager.getApplicationInfo(pkg, android.content.pm.PackageManager.MATCH_UNINSTALLED_PACKAGES or android.content.pm.PackageManager.MATCH_DISABLED_COMPONENTS) }
            catch (_: Exception) { return null }
        if (ai.flags and android.content.pm.ApplicationInfo.FLAG_INSTALLED == 0) return null
        return ai.enabled && !TvOwner.isHidden(ctx, pkg)
    }

    /** As conferências de agora. A que não se aplica nesta TV (sem Cast, por exemplo) fica fora do mapa. */
    fun checks(ctx: Context): Map<ObserverTrial.Check, Boolean> {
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
        val net = blackBox.snapshot()[ObserverCore.Signal.INTERNET]
        if (net != null && System.currentTimeMillis() - net.at <= ObserverCore.STALE_MS) m[ObserverTrial.Check.INTERNET] = net.value == 1L
        return m
    }

    /** O painel congelou [pkg]: guarda as conferências de antes. Chamar logo DEPOIS de congelar não serve: chamar antes. */
    fun beforeFreeze(ctx: Context): Map<ObserverTrial.Check, Boolean> = checks(ctx.applicationContext)

    @Synchronized fun startTrial(ctx: Context, pkg: String, before: Map<ObserverTrial.Check, Boolean>) {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val agora = System.currentTimeMillis()
        val lista = ObserverTrial.add(ObserverTrial.fromJson(p.getString("trials", null)), ObserverTrial.start(pkg, agora, before))
        val log = ObserverCore.appendLog(p.getString("log", null), ObserverCore.logEntry(agora, "trial_start", null, null, pkg, blackBox.snapshot()), agora)
        p.edit().putString("trials", ObserverTrial.toJson(lista)).putString("log", log).apply()
        trialsPending = true
    }

    /** Na batida da rede (5 min): decide as provas vencidas. Desfaz o congelamento que quebrou algo que funcionava. */
    @Synchronized fun checkTrials(ctx: Context) {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val lista = ObserverTrial.fromJson(p.getString("trials", null))
        if (lista.isEmpty()) { trialsPending = false; return }
        val agora = System.currentTimeMillis()
        val agoraChecks by lazy { checks(ctx) }
        var log = p.getString("log", null)
        val restantes = ArrayList<ObserverTrial.Trial>()
        var avisarSofy = false
        for (t in lista) {
            if (agora - t.at > ObserverTrial.EXPIRE_MS) continue
            // Alguém já descongelou à mão: a prova acabou.
            if (pkgOk(ctx, t.pkg) != false) continue
            when (val v = ObserverTrial.decide(t, agora, agoraChecks)) {
                ObserverTrial.Verdict.Wait -> restantes += t
                ObserverTrial.Verdict.Keep -> {
                    runCatching { SofyLearnTv.record(ctx, SofyScore.Action.FREEZE_TRIAL, SofyScore.Outcome.HIT) }
                    log = ObserverCore.appendLog(log, ObserverCore.logEntry(agora, "trial_kept", null, null, t.pkg, blackBox.snapshot()), agora)
                    runCatching { Diario.anotar(ctx, "tv", "Observer: ${t.pkg}", "congelado e conferido") }
                }
                is ObserverTrial.Verdict.Undo -> {
                    TvOwner.hide(ctx, t.pkg, false)
                    runCatching { OnDemandTv.forget(ctx, t.pkg) }   // quebrou algo: não volta a congelar sozinho depois de usado
                    val voltou = pkgOk(ctx, t.pkg) == true
                    // O Android recusou (shell fora do ar, DPM disse não): a prova fica para tentar na próxima batida (Codex, #335).
                    if (!voltou) { restantes += t; Log.w(TAG, "prova: ${t.pkg} quebrou ${v.broke}; descongelar falhou, tenta de novo"); continue }
                    runCatching { SofyLearnTv.record(ctx, SofyScore.Action.FREEZE_TRIAL, SofyScore.Outcome.UNDONE) }
                    log = ObserverCore.appendLog(log, ObserverCore.logEntry(agora, "trial_undone", null, null, t.pkg, blackBox.snapshot())
                        .put("broke", org.json.JSONArray(v.broke.map { it.name })).put("restored", voltou), agora)
                    runCatching { Diario.anotar(ctx, "tv", "Observer: ${t.pkg}", "congelamento desfeito: parou ${v.broke.joinToString { it.name }}") }
                    // Recado para a Sofy: ela agiu sozinha e desfez (ACTED_FELT). Nome e o que parou já no idioma da TV.
                    runCatching {
                        val nome = runCatching { ctx.packageManager.getApplicationInfo(t.pkg, 0).loadLabel(ctx.packageManager).toString() }.getOrDefault(t.pkg)
                        val parou = v.broke.joinToString(", ") { checkLabel(ctx, it) }
                        p.edit().putString("notes", ObserverCore.enqueue(p.getString("notes", null), ObserverCore.freezeUndoneNote(agora, nome, parou), agora)).apply()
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
    private fun checkLabel(ctx: Context, c: ObserverTrial.Check): String = ctx.getString(when (c) {
        ObserverTrial.Check.VOICE -> R.string.observer_check_voice
        ObserverTrial.Check.PLAY_STORE -> R.string.observer_check_play_store
        ObserverTrial.Check.SETTINGS -> R.string.observer_check_settings
        ObserverTrial.Check.CAST -> R.string.observer_check_cast
        ObserverTrial.Check.INTERNET -> R.string.observer_check_internet
    })

    // ---------------------------------------------------------------- recados (para o rosto do Observador, fase do mascote)

    /** Os recados que valem agora, do mais novo ao mais velho. Quem mostra escolhe a frase pelo [ObserverCore.Note.kind]. */
    fun notes(ctx: Context): List<ObserverCore.Note> {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        // Rede de segurança do dropCleared: recado de um estado que não está mais ativo não aparece (cobre a fila gravada
        // por uma versão anterior, que não tirava o recado quando o estado acabava).
        val ativos = p.getString("active", "").orEmpty().split(',').toSet()
        return ObserverCore.readNotes(p.getString("notes", null), System.currentTimeMillis())
            .filter { it.step != ObserverCore.Step.OBSERVED || it.kind.name in ativos }
    }

    /** adb (EXTRAS observer_notes, 25/11/2026): a fila crua, os estados ativos e quantos recados [notes] deixa passar. */
    fun notesRaw(ctx: Context): String {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val bruto = p.getString("notes", null)
        return "active=${p.getString("active", "")}\nlidos=${ObserverCore.readNotes(bruto, System.currentTimeMillis()).size} " +
            "visiveis=${notes(ctx).size}\nnotes=${bruto?.take(3000)}"
    }

    /** O rosto chama depois de mostrar um recado: ele não volta, e um novo do mesmo tipo pode entrar. */
    @Synchronized fun markSeen(ctx: Context, id: String) {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        p.edit().putString("notes", ObserverCore.markSeen(p.getString("notes", null), id, System.currentTimeMillis())).apply()
    }

    // ---------------------------------------------------------------- recados de fora do juiz e causa da queda (ideias 25 e 26)

    /** O normal desta casa para [signal] nesta hora da semana (linha de base), ou null se ainda não aprendeu. */
    fun normalOf(ctx: Context, signal: ObserverCore.Signal): Double? {
        val (hw, hd) = hours(System.currentTimeMillis())
        val b = base ?: runCatching { baseline(ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)) }.getOrNull()
        return b?.expected(signal, hw, hd)?.mean
    }

    /** Um recado que não veio do juiz (pilha do controle, ...): entra na fila e a Sofy decide onde contar. */
    fun enqueueNote(ctx: Context, n: ObserverCore.Note) {
        val p = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val n2 = synchronized(this) {
            val novo = ObserverCore.enqueue(p.getString("notes", null), n, n.at)
            p.edit().putString("notes", novo).apply()
            ObserverCore.readNotes(novo, System.currentTimeMillis()).size
        }
        Log.i(TAG, "recado na fila: ${n.typeKey} ${n.step} (fila=$n2)")
        // Grave ou "agi e você vai sentir": o celular fica sabendo mesmo quando ninguém chama a Sofy depois (ex.: PIN errado).
        if (n.severity == ObserverCore.Severity.CRITICAL || n.step == ObserverCore.Step.ACTED_FELT)
            Fundo.rodar { runCatching { SofyTv.phone(ctx) } }
    }

    @Volatile private var drop: DropCause.Episode? = null

    /** Cada amostra de rede: abre/acompanha/fecha a queda; ao fechar, pergunta ao roteador (fora desta thread) e anota a causa. */
    private fun trackDrop(ctx: Context, internet: Boolean, dbm: Int, now: Long) {
        val (open, closed) = DropCause.step(drop, internet, dbm, now)
        drop = open
        if (closed == null || now - closed.start < DropCause.MIN_DROP_MS) return
        val app = ctx.applicationContext
        Fundo.rodar("drop-cause") {
            val ups = runCatching { br.paulo.tvlauncher.network.UnifiCliente.tempoLigado(app) }.getOrDefault(emptyList())
            val r = DropCause.classify(closed, now, ups, System.currentTimeMillis()) ?: return@rodar
            val why = "${r.cause.name}: ${r.why}"
            logShadow(app, "drop_cause", why)
            runCatching { Diario.anotar(app, "tv", "Sofy: por que a internet caiu", r.why) }
            SofyBusTv.emit(app, SofyBus.Source.NETWORK, "drop_" + r.cause.name.lowercase(), ok = false, detail = "${r.minutes} min")
            app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("last_drop", JSONObject()
                .put("at", closed.start).put("minutes", r.minutes).put("cause", r.cause.name).put("why", r.why).toString()).apply()
        }
    }

    // ---------------------------------------------------------------- autoexame e contexto (ideias 38 e 6)

    private const val SELF_CHECK_GAP_MS = 6 * 3_600_000L
    @Volatile private var lastSelfCheck = 0L

    /** Quanto tempo o processo principal está de pé (o que a Sofy pode cobrar de cada peça). */
    private fun upSince(now: Long): Long = runCatching {
        now - (SystemClock.elapsedRealtime() - android.os.Process.getStartElapsedRealtime())
    }.getOrDefault(now)

    private fun pulse(ctx: Context, now: Long): SofySelfCheck.Pulse {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val log = ObserverCore.readLog(p.getString("log", null), now)
        var night = 0L
        for (i in 0 until log.length()) {
            val o = log.getJSONObject(i)
            if (o.optString("event") == "night" || o.optString("event") == "night_skipped") { night = maxOf(night, o.optLong("at")) }
        }
        return SofySelfCheck.Pulse(
            now = now, upSince = upSince(now),
            interactive = ctx.getSystemService(android.os.PowerManager::class.java)?.isInteractive == true,
            lastReadingAt = blackBox.snapshot().values.maxOfOrNull { it.at } ?: 0L,
            appsEventsAt = p.getLong("apps_events_at", 0L),
            startsTries = p.getInt("apps_starts_tries", 0), startsAt = p.getLong("apps_starts_at", 0L),
            startsLastResult = p.getString("apps_starts_last", "").orEmpty(),
            lastNightAt = night, lastEventAt = SofyBusTv.events(ctx).lastOrNull { it.source != SofyBus.Source.SOFY }?.at ?: 0L)
    }

    /**
     * A Sofy se acusa (ideia 38): a cada [SELF_CHECK_GAP_MS], na batida da rede. Defeito NOVO (que não estava na
     * conferência anterior) vai ao registro ("self_defect"), ao Diário e ao barramento; o que sumiu, "self_ok".
     */
    fun selfCheck(ctx: Context) {
        val now = System.currentTimeMillis()
        if (!selfCheckLocked(ctx, now)) return
        val app = ctx.applicationContext
        // Fora da trava do ObserverTv (revisor, 25/11/2026): estas vão à rede (até dezenas de segundos sem internet) e
        // leem as fichas dos apps; com a trava presa, o juiz e o logShadow do funil de teclas ficavam esperando.
        runCatching { SofyHouseTv.daily(app, now) }.onFailure { Log.w(TAG, "casa: $it") }   // ideias 27, 29 e 31
        runCatching { SofyGuardTv.daily(app, now) }.onFailure { Log.w(TAG, "guarda: $it") }   // ideias 46 e 48
        runCatching { SofyShareTv.daily(app, now) }.onFailure { Log.w(TAG, "lições entre TVs: $it") }   // ideia 40
        runCatching { SofyCommunityTv.daily(app, now) }.onFailure { Log.w(TAG, "fichas comunitárias: $it") }   // ideia 41
        runCatching { SofyFleetTv.daily(app, now) }.onFailure { Log.w(TAG, "rede de Sofys: $it") }   // B+, 27/11/2026
        runCatching { SofyRecipesTv.daily(app, now) }.onFailure { Log.w(TAG, "receitas: $it") }   // rede de Sofys, passo 4 (sombra)
        runCatching { SofyNormsTv.daily(app, now) }.onFailure { Log.w(TAG, "padrões da casa: $it") }   // plano D, passo 2
    }

    /** A parte do autoexame que mexe no estado do ObserverTv. false = ainda não era hora. */
    @Synchronized private fun selfCheckLocked(ctx: Context, now: Long): Boolean {
        if (now - lastSelfCheck < SELF_CHECK_GAP_MS) return false
        lastSelfCheck = now
        val app = ctx.applicationContext
        val p = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val found = SofySelfCheck.check(pulse(app, now))
        val before = p.getString("self_defects", "").orEmpty().split(',').filter { it.isNotEmpty() }.toSet()
        val nowSet = found.map { it.defect.name }.toSet()
        for (f in found) if (f.defect.name !in before) {
            logShadow(app, "self_defect", "${f.defect.name}: ${f.why}")
            runCatching { Diario.anotar(app, "tv", "Sofy: defeito meu", f.why) }
            SofyBusTv.emit(app, SofyBus.Source.SOFY, "self_defect", ok = false, detail = f.defect.name.lowercase())
            Log.w(TAG, "autoexame: ${f.defect} ${f.why}")
        }
        for (d in before - nowSet) logShadow(app, "self_ok", "$d: voltou a funcionar")
        p.edit().putString("self_defects", nowSet.joinToString(",")).apply()
        runCatching { versionGuard(app, p, now) }.onFailure { Log.w(TAG, "guarda da versão: $it") }
        return true
    }

    /**
     * Guarda de cada versão (ideia 5, [SofyVersionGuard]): na troca de versão congela os números da anterior (quedas no
     * barramento, que guarda 7 dias); depois compara. Cada piora é contada uma vez por versão; a Ilha só ouve da HOME lenta.
     */
    private fun versionGuard(app: Context, p: android.content.SharedPreferences, now: Long) {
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
        val told = g.optString("told").split(',').filter { it.isNotEmpty() }.toMutableSet()
        for (w in SofyVersionGuard.compare(prev, cur)) {
            if (!told.add(w.what.name)) continue
            logShadow(app, "version_worse", w.why)
            runCatching { Diario.anotar(app, "tv", "Sofy: a versão nova piorou", w.why) }
            SofyBusTv.emit(app, SofyBus.Source.SOFY, "version_worse", ok = false, detail = w.what.name.lowercase())
            if (w.what == SofyVersionGuard.What.HOME_SLOWER) {
                fun s(ms: Int?) = String.format(java.util.Locale.getDefault(), "%.1f", (ms ?: 0) / 1000.0)
                enqueueNote(app, ObserverCore.sofyNote(ObserverCore.Kind.VERSION_SLOWER, now, ObserverCore.Step.SUGGESTS, listOf(s(cur.homeOpenMs), s(prev.homeOpenMs))))
            }
        }
        g.put("told", told.joinToString(","))
        g.put("last", JSONObject().put("prev_v", prev.version).put("prev_open_ms", prev.homeOpenMs ?: JSONObject.NULL).put("cur_open_ms", cur.homeOpenMs ?: JSONObject.NULL)
            .put("prev_crashes_day", if (prev.hours > 0) prev.crashes / (prev.hours / 24) else JSONObject.NULL)
            .put("cur_crashes_day", if (cur.hours > 0) cur.crashes / (cur.hours / 24) else JSONObject.NULL).put("cur_hours", cur.hours))
        p.edit().putString("version_guard", g.toString()).apply()
    }

    private fun selfCheckJson(ctx: Context): org.json.JSONObject {
        val now = System.currentTimeMillis()
        val pu = pulse(ctx.applicationContext, now)
        val arr = org.json.JSONArray()
        for (f in SofySelfCheck.check(pu)) arr.put(org.json.JSONObject().put("defect", f.defect.name).put("why", f.why))
        return org.json.JSONObject().put("defects", arr).put("up_min", (now - pu.upSince) / 60_000)
            .put("starts_tries", pu.startsTries).put("starts_last", pu.startsLastResult)
    }

    /**
     * O contexto de um episódio de HOME lenta (ideia 6): há quanto tempo o processo está de pé (abriu a frio?), quanto
     * de memória o launcher usa e o que o barramento contou nos 10 minutos antes (backup? alarme? plugin?).
     */
    private fun slowContext(ctx: Context, now: Long): org.json.JSONObject {
        val rt = Runtime.getRuntime()
        val antes = SofyBus.around(SofyBusTv.events(ctx), now - 10 * 60_000L, now)
        return org.json.JSONObject()
            .put("process_up_min", (now - upSince(now)) / 60_000)
            .put("heap_used_mb", (rt.totalMemory() - rt.freeMemory()) / 1_048_576)
            .put("native_heap_mb", android.os.Debug.getNativeHeapAllocatedSize() / 1_048_576)
            .put("recent_events", org.json.JSONArray(antes.takeLast(10).map { it.key }))
            .put("version", br.paulo.tvlauncher.BuildConfig.VERSION_CODE)
            .put("aot", runCatching { br.paulo.tvlauncher.privilege.CompilarAot.estado(ctx) }.getOrDefault("unknown"))
            // #714 (30/11/2026): como foi a rodada de 600 quadros e o que esteve na tela antes (mundos e telas, com ms).
            .put("round", DesempenhoTv.ultimaRodada)
            .put("trail", ScreenTrail.texto())
    }

    // ---------------------------------------------------------------- adb e MCP

    /**
     * O mesmo retrato do [report], em JSON, para a ferramenta MCP `observer`: sinais (valor, unidade, idade), o que o
     * juiz vê agora (limites fixos + linha de base), o normal desta hora de cada sinal ("normal", quando já aprendido), recados na fila e as [logMax] linhas mais novas do registro. Só leitura.
     */
    fun reportJson(ctx: Context, logMax: Int = 30): org.json.JSONObject {
        val agora = System.currentTimeMillis()
        val snap = blackBox.snapshot()
        val sinais = org.json.JSONObject()
        val (hw, hd) = hours(agora)
        val b = base ?: runCatching { baseline(ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)) }.getOrNull()
        for ((s, r) in snap.entries.sortedBy { it.key.ordinal })
            sinais.put(s.name, org.json.JSONObject().put("value", r.value).put("unit", s.unit)
                .put("age_s", (agora - r.at) / 1000).put("in_black_box", blackBox.series(s).size)
                .apply { b?.expected(s, hw, hd)?.let { c -> put("normal", Math.round(c.mean)).put("normal_samples", c.n) } })
        val agoraJson = org.json.JSONArray()
        for (f in ObserverCore.judge(snap, agora, b, hw, hd))
            agoraJson.put(org.json.JSONObject().put("kind", f.kind.name).put("severity", f.severity.name).put("why", f.why))
        val log = ObserverCore.readLog(ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("log", null), agora)
        val logNovo = org.json.JSONArray()
        for (i in 0 until minOf(logMax, log.length())) logNovo.put(log.get(i))
        return org.json.JSONObject()
            .put("phase", 3).put("acts", true).put("running", app != null)
            .put("quiet_start_hour", runCatching { quietStart(ctx) }.getOrDefault(ObserverHabit.DEFAULT_HOUR))
            .put("signals", sinais).put("now", agoraJson)
            .put("notes", ObserverCore.toJson(notes(ctx)))
            .put("morning", runCatching { morning(ctx).toJson() }.getOrNull() ?: org.json.JSONObject.NULL)
            .put("packages", runCatching { packages(ctx).toJson() }.getOrNull() ?: org.json.JSONObject.NULL)
            .put("trials", runCatching { org.json.JSONArray(ObserverTrial.toJson(ObserverTrial.fromJson(ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("trials", null)))) }.getOrNull() ?: org.json.JSONArray())
            .put("checks", runCatching { org.json.JSONObject().apply { checks(ctx).forEach { (c, v) -> put(c.name, v) } } }.getOrNull() ?: org.json.JSONObject.NULL)
            .put("on_demand", runCatching { org.json.JSONArray(OnDemand.toJson(OnDemandTv.entries(ctx))) }.getOrNull() ?: org.json.JSONArray())
            .put("google_home_trim", runCatching { GoogleHomeTrimTv.json(ctx) }.getOrNull() ?: org.json.JSONObject.NULL)
            .put("apps", runCatching { AppProfileTv.report(ctx) }.getOrNull() ?: org.json.JSONObject.NULL)
            .put("self_check", runCatching { selfCheckJson(ctx) }.getOrNull() ?: org.json.JSONObject.NULL)
            .put("house_norms", runCatching { SofyNormsTv.json(ctx) }.getOrNull() ?: org.json.JSONObject.NULL)
            .put("ai_rules", runCatching { SofyRulesTv.json(ctx) }.getOrNull() ?: org.json.JSONObject.NULL)
            .put("learning", runCatching { SofyLearnTv.json(ctx) }.getOrNull() ?: org.json.JSONObject.NULL)
            .put("habits", runCatching { SofyHabitsTv.json(ctx) }.getOrNull() ?: org.json.JSONObject.NULL)
            .put("today", runCatching { SofyAnswersTv.todayJson(ctx) }.getOrNull() ?: org.json.JSONArray())
            .put("repair", runCatching { SofyRepairTv.reportJson(ctx) }.getOrNull() ?: org.json.JSONObject())
            .put("version_guard", runCatching { JSONObject(ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("version_guard", null)!!) }.getOrNull() ?: org.json.JSONObject.NULL)
            .put("events", runCatching { SofyBusTv.json(ctx) }.getOrNull() ?: org.json.JSONObject.NULL)
            .put("last_drop", runCatching { org.json.JSONObject(ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("last_drop", null)!!) }.getOrNull() ?: org.json.JSONObject.NULL)
            .put("controllers", runCatching { ControllerBatteryTv.json() }.getOrNull() ?: org.json.JSONArray())
            .put("night_plan", runCatching { org.json.JSONArray(SofyNight.plan(quietStart(ctx), br.paulo.tvlauncher.BackupNoturno.horarioEscolhido(ctx)).map {
                org.json.JSONObject().put("task", it.task.name).put("at", "%02d:%02d".format(it.minuteOfDay / 60, it.minuteOfDay % 60)).put("learned", it.learned) }) }.getOrNull() ?: org.json.JSONArray())
            .put("log_total", log.length()).put("log", logNovo)
    }

    fun report(ctx: Context): String = buildString {
        val agora = System.currentTimeMillis()
        appendLine("Observer (fase 3: observa, aprende, registra e desfaz congelamento que quebrou algo). ativa=${app != null}")
        val hab = habit(ctx)
        appendLine("madrugada começa às ${hab.quietStart()}h; uso por hora (0-23): " +
            (0 until 24).joinToString(" ") { h -> hab.hour(h)?.let { "${Math.round(it.use * 100)}%" } ?: "-" })
        appendLine("sinais (último valor, idade):")
        val snap = blackBox.snapshot()
        if (snap.isEmpty()) appendLine("  nenhum ainda (o primeiro chega com a amostra de rede, até 5 min)")
        for ((s, r) in snap.entries.sortedBy { it.key.ordinal })
            appendLine("  ${s.name} = ${r.value} ${s.unit} (${(agora - r.at) / 1000} s, ${blackBox.series(s).size} na caixa-preta)")
        val (hw, hd) = hours(agora)
        val f = ObserverCore.judge(snap, agora, base, hw, hd)
        appendLine("agora: " + if (f.isEmpty()) "tudo normal" else f.joinToString("; ") { "${it.kind} [${it.severity}] ${it.why}" })
        val m = morning(ctx)
        appendLine("manhã: " + if (m.night == null) "sem sonda nas últimas 20 h" else
            "noite de ${java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale.ROOT).format(m.night!!.at)} contra ${m.compared} anteriores; " +
            m.items.joinToString("; ") { "${it.signal.name} ${it.tonight} (normal ${it.usual}) ${it.change}" } +
            "; achados 24 h: ${m.events24h.ifEmpty { null } ?: "nenhum"}")
        runCatching { packages(ctx) }.getOrNull()?.let { inv ->
            appendLine("pacotes${if (inv.complete) "" else " (só os visíveis: versão sem QUERY_ALL_PACKAGES)"}: ${inv.total} (${inv.system} de sistema, ${inv.frozen.size} congelados); por risco ${inv.byRisk}; " +
                "sem ficha ${inv.unknown.size}" + inv.unknown.take(20).joinToString("") { "\n  ? ${it.name}${if (it.system) " (sistema)" else ""}" })
        }
        val provas = ObserverTrial.fromJson(ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("trials", null))
        appendLine("provas: " + if (provas.isEmpty()) "nenhuma" else provas.joinToString("; ") { "${it.pkg} há ${(agora - it.at) / 60_000} min" })
        appendLine("conferências: " + runCatching { checks(ctx).entries.joinToString(" ") { "${it.key.name}=${it.value}" } }.getOrDefault("?"))
        appendLine(runCatching { OnDemandTv.report(ctx) }.getOrDefault("sob demanda: ?"))
        appendLine(runCatching { GoogleHomeTrimTv.report(ctx) }.getOrDefault("launcher do Google: ?"))
        val n = notes(ctx)
        appendLine("recados na fila: ${n.size}" + n.joinToString("") { "\n  ${it.kind} ${it.severity}${if (it.seen) " (visto)" else ""}" })
        val log = ObserverCore.readLog(ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("log", null), agora)
        appendLine("registro (${log.length()} linhas, as 10 mais novas):")
        for (i in 0 until minOf(10, log.length())) {
            val o = log.getJSONObject(i)
            appendLine("  ${java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale.ROOT).format(o.getLong("at"))} " +
                "${o.optString("event")} ${o.optString("kind")}: ${o.optString("why")}")
        }
    }
}
