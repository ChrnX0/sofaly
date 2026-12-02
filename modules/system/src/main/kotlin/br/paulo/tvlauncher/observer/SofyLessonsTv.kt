package br.paulo.tvlauncher.observer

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
        }.onFailure { Log.w(TAG, "anotar: $it") }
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
        }.onFailure { Log.w(TAG, "versão: $it") }
        scanExits(ctx)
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
        }.onFailure { Log.w(TAG, "saídas: $it") }
    }

    fun json(ctx: Context): JSONObject = SofyLessons.toJson(read(ctx))
    fun report(ctx: Context): String = SofyLessons.report(read(ctx))
}
