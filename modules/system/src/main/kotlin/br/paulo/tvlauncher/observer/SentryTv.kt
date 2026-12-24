package br.paulo.tvlauncher.observer

import android.content.Context
import android.os.Build
import android.util.Log
import br.paulo.tvlauncher.ClockAge
import br.paulo.tvlauncher.Http
import br.paulo.tvlauncher.settings.Extras
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Quedas do launcher para o Sentry (opt-in, DESLIGADO de fábrica, à parte do "Ajudar outras casas": é outro "Sim").
 * Porquê/para quê/como: ver [SentryEnvelope]. Fora do boot e da abertura: roda só no autoexame diário (rede, fora da tela),
 * lendo os arquivos que o [RegistroErros] já grava; a queda em si não ganha nem um byte de rede.
 */
object SentryTv {
    /** DSN do projeto "sofaly-tv" (não é segredo: só aceita eventos). Vazio = recurso inexistente neste build. */
    const val DSN = "https://a7cd074ad8f24fd947e9956bda56f644@o4511327326568448.ingest.us.sentry.io/4512601752797184"
    const val KEY = "sentry_report"
    /** Versão do texto aceito (como [SofyConsent]): mudou o que vai, suba e a TV pergunta de novo. */
    const val VERSION = 1
    private const val TAG = "TvLauncher.Sentry"
    private const val GAP_MS = 6 * 3_600_000L
    private const val MAX_AGE_MS = 3 * 24 * 3_600_000L

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(ObserverStore.PREFS, Context.MODE_PRIVATE)

    /** Lê no máximo [max] bytes (InputStream.readNBytes só existe no Android 13+). */
    private fun lerAte(s: java.io.InputStream, max: Int): String {
        val out = java.io.ByteArrayOutputStream(); val buf = ByteArray(8192)
        while (out.size() < max) { val n = s.read(buf); if (n <= 0) break; out.write(buf, 0, n) }
        return out.toString("UTF-8")
    }

    /** O endereço de envio, para a tela "Ver o que vai hoje" (null sem DSN). */
    fun url(): String? = SentryEnvelope.parseDsn(DSN)?.url

    fun available() = SentryEnvelope.parseDsn(DSN) != null
    fun on(ctx: Context) = available() && Extras.numero(ctx, KEY, 0) == VERSION
    fun set(ctx: Context, on: Boolean) = Extras.definirNumero(ctx, KEY, if (on) VERSION else 0)

    /** Um evento pronto para sair. [key] = o que vai para a lista de "já enviados"; [anrAt] = hora do ANR (ou 0). */
    private class Item(val key: String, val event: JSONObject, val anrAt: Long = 0L)

    private fun versionCode(app: Context): Long? = try {
        val pi = app.packageManager.getPackageInfo(app.packageName, 0)
        if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else @Suppress("DEPRECATION") pi.versionCode.toLong()
    } catch (_: Exception) { null }

    private fun newId() = UUID.randomUUID().toString().replace("-", "")

    /**
     * O que está esperando para ir: quedas (arquivos do [RegistroErros]), travas (ANR) e lentidão, nesta ordem, os MESMOS
     * eventos que o envio faz (a tela "Ver o que vai hoje" mostra isto). Não envia nem conta nada.
     * [slow] = (quadro lento de agora, o da versão anterior) só se piorou; quem mede é o :ui ([DesempenhoTv]).
     */
    private fun pending(app: Context, now: Long, code: Long, sent: List<String>, anrAt: Long, slow: Pair<Int, Int>?): List<Item> {
        val rel = "${app.packageName}@$code"
        val model = Build.MODEL ?: "?"
        val androidVer = Build.VERSION.RELEASE ?: "?"
        val out = ArrayList<Item>()
        for (e in RegistroErros.listar(app)) {
            if (e.arquivo.name in sent || !(e.queda || e.teste) || !e.daVersao(code) || ClockAge.of(e.quando, now) > MAX_AGE_MS) continue
            val chain = SentryEnvelope.parseStack(e.texto)
            if (chain.isEmpty()) continue
            out.add(Item(e.arquivo.name, SentryEnvelope.event(newId(), e.quando, rel, model, androidVer, chain, fatal = true)))
        }
        if (Build.VERSION.SDK_INT >= 30) runCatching {
            val am = app.getSystemService(android.app.ActivityManager::class.java)
            val lista = am?.getHistoricalProcessExitReasons(app.packageName, 0, 0).orEmpty()
                .filter { it.reason == android.app.ApplicationExitInfo.REASON_ANR && it.timestamp > anrAt && ClockAge.of(it.timestamp, now) <= MAX_AGE_MS }
                .sortedBy { it.timestamp }
            for (i in lista) {
                val txt = runCatching { i.traceInputStream?.use { st -> lerAte(st, 300_000) } }.getOrNull().orEmpty()
                val chain = SentryEnvelope.parseAnr(txt)
                // Sem pilha: não há o que mandar, mas conta como lida (anrAt anda e ela não volta).
                out.add(Item("anr@${i.timestamp}", if (chain.isEmpty()) JSONObject() else SentryEnvelope.event(newId(), i.timestamp, rel, model, androidVer, chain, fatal = false), i.timestamp))
            }
        }
        val slowKey = "slow@$code"
        if (slow != null && slowKey !in sent) out.add(Item(slowKey, SentryEnvelope.slowEvent(newId(), now, rel, model, androidVer, slow.first, slow.second)))
        return out
    }

    private fun readSent(p: android.content.SharedPreferences) = (p.getString("sentry_sent", "") ?: "").split('|').filter { it.isNotEmpty() }

    /** Para a tela "Ver o que vai hoje": os eventos que sairiam agora (sem enviar). Vazio se nada espera. */
    fun todayBody(ctx: Context, slow: Pair<Int, Int>?): org.json.JSONArray {
        val app = ctx.applicationContext
        val arr = org.json.JSONArray()
        val code = versionCode(app) ?: return arr
        val p = prefs(app)
        pending(app, System.currentTimeMillis(), code, readSent(p), p.getLong("sentry_anr_at", 0L), slow)
            .filter { it.event.length() > 0 }.take(SentryEnvelope.TOTAL).forEach { arr.put(it.event) }
        return arr
    }

    /** Grava e loga por que o ciclo terminou (só motivo e números: nada da TV, da casa ou do erro). Some a "barreira silenciosa". */
    private fun note(p: android.content.SharedPreferences, now: Long, why: String) {
        Log.i(TAG, why)
        p.edit().putLong("sentry_last_at", now).putString("sentry_last", why).apply()
    }

    /**
     * Para a tela "Ver o que vai hoje": onde o envio está (não vai para lugar nenhum). A trava de 6 h e o teto do dia
     * aparecem aqui, junto com o motivo do último ciclo, para ninguém adivinhar por que um erro não saiu.
     */
    fun state(ctx: Context, now: Long): JSONObject {
        val p = prefs(ctx.applicationContext)
        val counts = HashMap<String, Int>()
        val day = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date(now))
        if (p.getString("sentry_day", "") == day) runCatching {
            val o = JSONObject(p.getString("sentry_counts", "{}") ?: "{}")
            o.keys().forEach { counts[it] = o.getInt(it) }
        }
        val lastTry = p.getLong("sentry_at", 0L)
        val waitMin = if (lastTry == 0L) 0L else ((GAP_MS - ClockAge.of(lastTry, now)).coerceAtLeast(0L) + 59_999L) / 60_000L
        return JSONObject()
            .put("consent", on(ctx))
            .put("wait_before_next_try_min", waitMin)
            .put("sent_today", counts["*"] ?: 0)
            .put("daily_cap", SentryEnvelope.TOTAL)
            .put("already_sent_keys", readSent(p).size)
            .put("last_cycle", p.getString("sentry_last", "-"))
    }

    /**
     * Todas dividem o MESMO teto do dia ([SentryEnvelope.allow]). Rede ruim: para e tenta de novo no próximo ciclo.
     */
    fun daily(ctx: Context, now: Long, slow: Pair<Int, Int>? = null) {
        val app = ctx.applicationContext
        val dsn = SentryEnvelope.parseDsn(DSN) ?: return
        if (!on(app)) return
        val p = prefs(app)
        if (ClockAge.of(p.getLong("sentry_at", 0L), now) < GAP_MS) return
        p.edit().putLong("sentry_at", now).apply()

        val day = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date(now))
        val counts = HashMap<String, Int>()
        if (p.getString("sentry_day", "") == day) runCatching {
            val o = JSONObject(p.getString("sentry_counts", "{}") ?: "{}")
            o.keys().forEach { counts[it] = o.getInt(it) }
        }
        val sent = readSent(p).toMutableList()
        val code = versionCode(app) ?: return note(p, now, "sem versionCode")
        var anrAt = p.getLong("sentry_anr_at", 0L)

        val todo = pending(app, now, code, sent, anrAt, slow)
        var ok = 0; var capped = 0; var failed: String? = null
        for (item in todo) {
            val ev = item.event
            val empty = ev.length() == 0
            val fp = if (empty) null else ev.getJSONArray("fingerprint").join("|")
            if (!empty && !SentryEnvelope.allow(counts, fp!!)) { capped++; sent.add(item.key); if (item.anrAt > 0) anrAt = item.anrAt; continue }
            if (!empty) {
                val body = SentryEnvelope.envelope(dsn, ev, now).toByteArray()
                val r = runCatching {
                    Http.call(Http.Request(dsn.url, method = "POST", body = body, contentType = "application/x-sentry-envelope",
                        headers = mapOf("X-Sentry-Auth" to dsn.auth), userAgent = "sofaly-tv/1", redirects = Http.Redirects.None)) { r -> r.code }
                }
                val httpCode = r.getOrNull()
                if (httpCode == null || httpCode !in 200..299) {
                    failed = httpCode?.let { "post $it" } ?: "post falhou (${r.exceptionOrNull()?.javaClass?.simpleName})"
                    SentryEnvelope.giveBack(counts, fp!!); break
                }
                ok++
            }
            sent.add(item.key); if (item.anrAt > 0) anrAt = item.anrAt
        }
        p.edit().putString("sentry_day", day).putString("sentry_counts", JSONObject(counts as Map<*, *>).toString())
            .putLong("sentry_anr_at", anrAt).putString("sentry_sent", sent.takeLast(60).joinToString("|")).apply()
        note(p, now, SentryEnvelope.summary(todo.size, ok, capped, failed))
    }
}
