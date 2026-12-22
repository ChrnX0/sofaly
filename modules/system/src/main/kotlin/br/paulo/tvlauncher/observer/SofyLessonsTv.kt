package br.paulo.tvlauncher.observer

import br.paulo.tvlauncher.safeSummary
import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.util.Log
import org.json.JSONObject

/**
 * A parte Android de [SofyLessons]: anota cada lição que voltou a acontecer nesta TV, avisa o barramento
 * ("sofy.lesson_*", que não abre caso de conserto) e confere em sombra a aposta da instalação. Nada é consertado aqui.
 * Prefs "sofy_lessons", fora do backup: é a história desta TV.
 */
object SofyLessonsTv {
    private const val TAG = "TvLauncher.SofyLessons"
    const val PREFS = "sofy_lessons"

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun read(ctx: Context) = SofyLessons.fromJson(runCatching { JSONObject(prefs(ctx).getString("book", null) ?: "{}") }.getOrNull())
    private fun write(ctx: Context, b: SofyLessons.Book) { prefs(ctx).edit().putString("book", SofyLessons.toJson(b).toString()).apply() }

    @Synchronized fun note(ctx: Context, l: SofyLessons.Lesson, detail: String = "", at: Long = System.currentTimeMillis()) {
        runCatching {
            write(ctx, SofyLessons.note(read(ctx), l, at, detail))
            SofyBusTv.emit(ctx, SofyBus.Source.SOFY, "lesson_${l.name.lowercase()}", ok = false, detail = detail.take(SofyLessons.MAX_DETAIL))
            ObserverStore.logShadow(ctx.applicationContext, "lesson", "${l.name.lowercase()} ${detail.take(SofyLessons.MAX_DETAIL)}".trim())
        }.onFailure { Log.w(TAG, "anotar: ${it.safeSummary()}") }
    }

    /** O instalador recusou a atualização (Atualizador.Resultado). */
    fun installFailed(ctx: Context, status: Int, msg: String?) {
        val l = SofyLessons.installCause(status, msg) ?: return
        note(ctx, l, SofyLessons.installCode(msg).ifEmpty { "status $status" })
    }

    /**
     * Uma vez por processo, no começo: se a versão mudou desde a última vez, uma instalação deu certo e a aposta
     * pendente ("reiniciar resolve") é conferida contra o último boot.
     */
    @Synchronized fun onStart(ctx: Context, versionCode: Long) {
        runCatching {
            val p = prefs(ctx)
            val antes = p.getLong("version", 0L)
            p.edit().putLong("version", versionCode).apply()
            if (antes == 0L || antes == versionCode) return
            val now = System.currentTimeMillis()
            val (b, v) = SofyLessons.installed(read(ctx), now - SystemClock.elapsedRealtime(), now)
            if (v != null) {
                write(ctx, b)
                ObserverStore.logShadow(ctx.applicationContext, "lesson_cure", "install_system_memory reboot=${v.name.lowercase()}")
            }
        }.onFailure { Log.w(TAG, "versão: ${it.safeSummary()}") }
        scanExits(ctx)
        scanBus(ctx)
    }

    /** Lê as saídas de processo novas deste pacote (Android 11+) e anota as que são lição. Barato; chamar fora da tela. */
    @Synchronized fun scanExits(ctx: Context) {
        if (Build.VERSION.SDK_INT < 30) return
        runCatching {
            val app = ctx.applicationContext
            val am = app.getSystemService(ActivityManager::class.java) ?: return
            val pkg = app.packageName
            val b0 = read(app)
            var b = b0
            val novas = am.getHistoricalProcessExitReasons(pkg, 0, 0).filter { it.timestamp > b0.exitsSeenUntil }.sortedBy { it.timestamp }
            for (e in novas) {
                val l = SofyLessons.exitCause(e.reason, e.description, e.processName ?: pkg, pkg) ?: continue
                val d = SofyLessons.exitDetail(e.processName ?: pkg, pkg)
                b = SofyLessons.note(b, l, e.timestamp, d)
                SofyBusTv.emit(app, SofyBus.Source.SOFY, "lesson_${l.name.lowercase()}", ok = false, detail = d)
                ObserverStore.logShadow(app, "lesson", "${l.name.lowercase()} $d")
            }
            val ate = novas.maxOfOrNull { it.timestamp } ?: b0.exitsSeenUntil
            if (b != b0 || ate != b0.exitsSeenUntil) write(app, b.copy(exitsSeenUntil = maxOf(ate, b0.exitsSeenUntil)))
        }.onFailure { Log.w(TAG, "saídas: ${it.safeSummary()}") }
    }

    /** Lê o rastro do PIN no barramento desde a última leitura e anota o contador que voltou para trás. */
    @Synchronized fun scanBus(ctx: Context) {
        runCatching {
            val app = ctx.applicationContext
            val b0 = read(app)
            val ev = SofyBusTv.events(app)
            val ate = ev.maxOfOrNull { it.at } ?: return
            if (ate <= b0.busSeenUntil) return
            // Relê a janela inteira do esquecimento (o erro anterior pode ser de antes da última leitura); só conta o novo.
            var b = b0
            for (pb in SofyLessons.pinWentBack(ev.filter { it.at > b0.busSeenUntil - SofyLessons.PIN_FORGET_MS })) {
                if (pb.at <= b0.busSeenUntil) continue
                val d = "${pb.area} ${pb.before}->${pb.now}"
                b = SofyLessons.note(b, SofyLessons.Lesson.PIN_COUNTER_WENT_BACK, pb.at, d)
                SofyBusTv.emit(app, SofyBus.Source.SOFY, "lesson_pin_counter_went_back", ok = false, detail = d)
                ObserverStore.logShadow(app, "lesson", "pin_counter_went_back $d")
            }
            for ((at, l) in SofyLessons.busLessons(ev.filter { it.at > b0.busSeenUntil })) {
                b = SofyLessons.note(b, l, at)
                SofyBusTv.emit(app, SofyBus.Source.SOFY, "lesson_${l.name.lowercase()}", ok = false)
                ObserverStore.logShadow(app, "lesson", l.name.lowercase())
            }
            write(app, b.copy(busSeenUntil = ate))
        }.onFailure { Log.w(TAG, "barramento: ${it.safeSummary()}") }
    }

    /** As rotas do painel que já pediram o PIN, só na memória (volta vazio a cada início: aprende de novo). */
    @Volatile private var panelLearned: Set<String> = emptySet()

    /**
     * Cada resposta do painel (PainelWeb.atender). Barato: só olha o corpo das recusas 403. Nunca guarda o corpo, o
     * caminho inteiro nem quem pediu; o detalhe é método + família da rota.
     */
    fun panelSaw(ctx: Context, method: String, path: String, code: Int, body: ByteArray?, elevated: Boolean, requestBody: () -> String?) {
        val route = SofyLessons.panelRoute(method, path) ?: return
        val refused = code == 403 && body != null && body.size < 4096 && String(body, Charsets.UTF_8).contains("\"precisaPin\":true")
        if (!refused && (code !in 200..299 || elevated || route !in panelLearned)) return
        val hasPin = runCatching { requestBody() }.getOrNull()?.contains("\"pin\"") == true
        val (_, acusou) = synchronized(this) {
            SofyLessons.panelSaw(panelLearned, route, code, refused, elevated, hasPin).also { panelLearned = it.first }
        }
        if (acusou) note(ctx, SofyLessons.Lesson.PANEL_CHANGE_WITHOUT_PIN, SofyLessons.panelFamily(route))
    }

    /** Uma rodada da HOME fechou (DesempenhoTv): mediana do issue draw em microssegundos. Chamar fora da tela. */
    @Synchronized fun drawRound(ctx: Context, issueUs: Int, slowPct: Int = -1) {
        runCatching {
            val app = ctx.applicationContext
            val (b, detalhe) = SofyLessons.drawRound(read(app), issueUs)
            val (b2, lentos) = if (slowPct < 0) b to null else SofyLessons.jankRound(b, slowPct)
            write(app, b2)
            if (detalhe != null) note(app, SofyLessons.Lesson.HOME_DRAW_COST_UP, detalhe)
            if (lentos != null) note(app, SofyLessons.Lesson.HOME_JANK_UP, lentos)
        }.onFailure { Log.w(TAG, "quadros: ${it.safeSummary()}") }
    }

    /** Uma rodada de trocas de mundo da barra (porcentagem de quadros lentos durante as trocas). */
    @Synchronized fun switchRound(ctx: Context, slowPct: Int) {
        runCatching {
            val app = ctx.applicationContext
            val (b, detalhe) = SofyLessons.switchRound(read(app), slowPct)
            write(app, b)
            if (detalhe != null) note(app, SofyLessons.Lesson.WORLD_SWITCH_JANK_UP, detalhe)
        }.onFailure { Log.w(TAG, "trocas: ${it.safeSummary()}") }
    }

    private var vpnRefused = ""
    private var vpnRefusedAt = 0L

    /** Cada OK na linha da VPN (Configurações > Rede): qual app tentou fixar e se o Android aceitou. */
    @Synchronized fun vpnTried(ctx: Context, pkg: String, pinned: Boolean) {
        val now = System.currentTimeMillis()
        if (SofyLessons.vpnStuck(vpnRefused, vpnRefusedAt, pkg, pinned, now)) note(ctx, SofyLessons.Lesson.VPN_SAME_REFUSAL, "recusou de novo")
        if (pinned) { vpnRefused = ""; vpnRefusedAt = 0L } else { vpnRefused = pkg; vpnRefusedAt = now }
    }

    /** As listas guardadas que pularam itens desde a última vez ([StoreSkips]); chamar no autoexame. */
    fun scanStores(ctx: Context) {
        val d = SofyLessons.skipsDetail(StoreSkips.drain())
        if (d.isNotEmpty()) note(ctx, SofyLessons.Lesson.STORE_ITEM_SKIPPED, d)
        val f = SofyLessons.skipsDetail(HttpFailures.drain())
        if (f.isNotEmpty()) note(ctx, SofyLessons.Lesson.NETWORK_HOST_FAILING, f)
        val now = System.currentTimeMillis()
        val ev by lazy { runCatching { SofyBusTv.events(ctx) }.getOrDefault(emptyList()) }
        // As lições abaixo olham um ESTADO (ou uma janela que anda) a cada autoexame: cada uma só é anotada quando a condição
        // começa ([SofyLessons.noteState]), não a cada 6 h enquanto dura (caça 02/12/2026).
        // #1023: o livro de imagens agora conta os ícones do sistema; sobe demais = a HOME está perto do low memory killer.
        runCatching { SofyLessons.imageMemory(br.paulo.tvlauncher.image.ImageTally.group(br.paulo.tvlauncher.image.ImageLedger.live())) }
            .onSuccess { m -> noteState(ctx, SofyLessons.Lesson.IMAGE_MEMORY_HIGH, m?.let { setOf("") }, m.orEmpty(), now) }
        // #1061: tipo de evento que só falha (31 de 31 em 24 h) = marcação errada do evento.
        runCatching { SofyLessons.alwaysFailingKinds(ev, now - 86_400_000L) }.onSuccess { k ->
            noteState(ctx, SofyLessons.Lesson.EVENT_ALWAYS_FAILS, k.map { it.first }.toSet(), SofyLessons.alwaysFailing(ev, now - 86_400_000L).orEmpty(), now)
        }
        // #1069: descansos com vídeo na lista e nenhum tocado em 7 dias = vídeo enviado e nunca visto.
        runCatching { SofyLessons.videoNeverPlayed(ev, now - 7 * 86_400_000L) }
            .onSuccess { v -> noteState(ctx, SofyLessons.Lesson.SLEEP_VIDEO_NEVER_PLAYED, v?.let { setOf("") }, v.orEmpty(), now) }
        // #1092: espaço interno caindo rápido (medidas guardadas por [diskSample] a cada 30 min, pela batida do Observer).
        runCatching { SofyLessons.diskFalling(diskSamples(ctx), now) }
            .onSuccess { d -> noteState(ctx, SofyLessons.Lesson.DISK_FALLING_FAST, d?.let { setOf("") }, d.orEmpty(), now) }
        // #1084: telas fechadas que continuam na memória.
        runCatching { ScreenTrail.presas() }.onSuccess { p ->
            noteState(ctx, SofyLessons.Lesson.SCREEN_LEAKED, SofyLessons.screenLeakKeys(p), SofyLessons.screenLeak(p).orEmpty(), now)
        }
        // #1053: com o protetor aberto o processo devia ficar abaixo de ~200 MB. Só mede (Debug.getMemoryInfo é caro) se ele está aberto;
        // fechado, a condição acabou (o próximo descanso pesado conta de novo).
        if (br.paulo.tvlauncher.TvScreensaver.isOpen()) {
            val pssMb = runCatching { android.os.Debug.MemoryInfo().also { android.os.Debug.getMemoryInfo(it) }.totalPss / 1024 }.getOrDefault(0)
            val m = SofyLessons.sleepMemory(pssMb, true)
            noteState(ctx, SofyLessons.Lesson.SLEEP_MEMORY_HIGH, m?.let { setOf("") }, m.orEmpty(), now)
        } else noteState(ctx, SofyLessons.Lesson.SLEEP_MEMORY_HIGH, null, "", now)
    }

    /** Uma lição de estado ([SofyLessons.noteState]): grava o que está valendo e só avisa o barramento quando começou agora. */
    @Synchronized fun noteState(ctx: Context, l: SofyLessons.Lesson, keys: Set<String>?, detail: String, at: Long = System.currentTimeMillis()) {
        runCatching {
            val b0 = read(ctx)
            val (b, anotou) = SofyLessons.noteState(b0, l, keys, at, detail)
            if (b != b0) write(ctx, b)
            if (!anotou) return
            SofyBusTv.emit(ctx, SofyBus.Source.SOFY, "lesson_${l.name.lowercase()}", ok = false, detail = detail.take(SofyLessons.MAX_DETAIL))
            ObserverStore.logShadow(ctx.applicationContext, "lesson", "${l.name.lowercase()} ${detail.take(SofyLessons.MAX_DETAIL)}".trim())
        }.onFailure { Log.w(TAG, "anotar estado: ${it.safeSummary()}") }
    }

    /**
     * Uma medida do espaço livre (MB) da batida do Observer. Fica numa lista própria destas prefs, não no barramento: 48 linhas
     * por dia empurravam para fora do registro de 500 linhas os eventos que os outros leitores de 7 dias precisam.
     */
    @Synchronized fun diskSample(ctx: Context, mb: Long, at: Long = System.currentTimeMillis()) {
        runCatching {
            val p = prefs(ctx)
            val antes = p.getString(KEY_DISK, null)
            val novo = SofyLessons.diskSamplesToString(SofyLessons.diskSample(SofyLessons.diskSamplesOf(antes), at, mb))
            if (novo != antes) p.edit().putString(KEY_DISK, novo).apply()
        }.onFailure { Log.w(TAG, "disco: ${it.safeSummary()}") }
    }

    private const val KEY_DISK = "disk_samples"
    private fun diskSamples(ctx: Context) = SofyLessons.diskSamplesOf(prefs(ctx).getString(KEY_DISK, null))

    fun json(ctx: Context): JSONObject = SofyLessons.toJson(read(ctx))
    fun report(ctx: Context): String = SofyLessons.report(read(ctx))
}
