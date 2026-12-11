package br.paulo.tvlauncher.observer

import android.content.Context
import android.os.Build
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
    const val DSN = ""
    const val KEY = "sentry_report"
    /** Versão do texto aceito (como [SofyConsent]): mudou o que vai, suba e a TV pergunta de novo. */
    const val VERSION = 1
    private const val GAP_MS = 6 * 3_600_000L
    private const val MAX_AGE_MS = 3 * 24 * 3_600_000L

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(ObserverStore.PREFS, Context.MODE_PRIVATE)

    fun available() = SentryEnvelope.parseDsn(DSN) != null
    fun on(ctx: Context) = available() && Extras.numero(ctx, KEY, 0) == VERSION
    fun set(ctx: Context, on: Boolean) = Extras.definirNumero(ctx, KEY, if (on) VERSION else 0)

    fun daily(ctx: Context, now: Long) {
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
        val sent = (p.getString("sentry_sent", "") ?: "").split('|').filter { it.isNotEmpty() }.toMutableList()
        val code = try {
            val pi = app.packageManager.getPackageInfo(app.packageName, 0)
            if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else @Suppress("DEPRECATION") pi.versionCode.toLong()
        } catch (_: Exception) { return }

        for (e in RegistroErros.listar(app)) {
            if (e.arquivo.name in sent || !e.queda || !e.daVersao(code) || ClockAge.of(e.quando, now) > MAX_AGE_MS) continue
            val chain = SentryEnvelope.parseStack(e.texto)
            if (chain.isEmpty()) continue
            if (!SentryEnvelope.allow(counts, SentryEnvelope.fingerprint(chain))) { sent.add(e.arquivo.name); continue }
            val ev = SentryEnvelope.event(UUID.randomUUID().toString().replace("-", ""), e.quando, "${app.packageName}@$code",
                Build.MODEL ?: "?", Build.VERSION.RELEASE ?: "?", chain, fatal = true)
            val body = SentryEnvelope.envelope(dsn, ev, now).toByteArray()
            val ok = runCatching {
                Http.call(Http.Request(dsn.url, method = "POST", body = body, contentType = "application/x-sentry-envelope",
                    headers = mapOf("X-Sentry-Auth" to dsn.auth), userAgent = "sofaly-tv/1", redirects = Http.Redirects.None)) { it.code in 200..299 }
            }.getOrDefault(false)
            if (ok) sent.add(e.arquivo.name) else { counts.clear(); break }   // rede ruim: tenta de novo no próximo ciclo
        }
        p.edit().putString("sentry_day", day).putString("sentry_counts", JSONObject(counts as Map<*, *>).toString())
            .putString("sentry_sent", sent.takeLast(60).joinToString("|")).apply()
    }
}
