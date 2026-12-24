package br.paulo.tvlauncher.observer

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/**
 * Parte PURA do envio de quedas ao Sentry (SentryEnvelopeTest). Sem Android, sem rede.
 *
 * Porquê: erros repetidos em muitas casas só aparecem juntos num painel; a Sofy local só vê a própria TV.
 * Para quê: o Paulo e a IA acham o defeito de código que derruba várias TVs. Como: monta o "envelope" do Sentry
 * (formato aberto, 3 linhas de JSON) à mão, em vez de pôr o SDK oficial (pesado para a TV de 2 GB e de 32 bits, e
 * traz coleta própria que não controlamos). Só vai: tipo da exceção, pilha de CÓDIGO (classe.método:linha), versão,
 * modelo e Android. NUNCA vai: mensagem da exceção (pode ter URL de lista IPTV, nome de canal ou de app), nome, e-mail,
 * IP, telas visitadas, nada que a pessoa digitou.
 */
object SentryEnvelope {
    class Dsn(val key: String, val host: String, val project: String) {
        val url get() = "https://$host/api/$project/envelope/"
        val auth get() = "Sentry sentry_version=7, sentry_key=$key, sentry_client=sofaly-tv/1"
    }

    /** "https://CHAVE@oNNN.ingest.us.sentry.io/PROJETO" -> [Dsn]; vazio ou torto = null (recurso desligado). */
    fun parseDsn(text: String): Dsn? {
        val m = Regex("""^https://([0-9a-f]{16,64})@([A-Za-z0-9.\-]+)/(\d+)$""").matchEntire(text.trim()) ?: return null
        return Dsn(m.groupValues[1], m.groupValues[2], m.groupValues[3])
    }

    class Frame(val function: String, val module: String, val lineno: Int?)
    class Exc(val type: String, val frames: List<Frame>)

    private val FRAME = Regex("""^\s+at ([\w.$<>\-]+)\.([\w$<>\-]+)\((?:[^:)]*)(?::(\d+))?\)""")
    private val HEAD = Regex("""^(?:Caused by: )?([A-Za-z_][\w.$]*)(?::.*)?$""")

    /** Lê o texto de RegistroErros (a pilha vem depois da linha em branco). A MENSAGEM de cada exceção é jogada fora. */
    fun parseStack(fileText: String): List<Exc> {
        val body = fileText.substringAfter("\n\n", "")
        val out = ArrayList<Exc>()
        var type: String? = null
        var frames = ArrayList<Frame>()
        fun fecha() { type?.let { out.add(Exc(it, frames)) }; frames = ArrayList() }
        for (line in body.lineSequence()) {
            val f = FRAME.find(line)
            if (f != null) { if (type != null) frames.add(Frame(f.groupValues[2], f.groupValues[1], f.groupValues[3].toIntOrNull())); continue }
            if (line.startsWith("\t") || line.startsWith(" ") || line.startsWith("…")) continue   // "... 5 more", "Suppressed"
            val h = HEAD.find(line.trim()) ?: continue
            if (h.groupValues[1].contains('.') || line.startsWith("Caused by: ")) { fecha(); type = h.groupValues[1] }
        }
        fecha()
        return out
    }

    /**
     * Trava (ANR): o Android guarda o traço de todas as threads (ApplicationExitInfo.traceInputStream). Só entram as
     * linhas "at classe.método(Arquivo:linha)" da thread "main": nome de código, nunca texto de tela, endereço ou dado.
     */
    fun parseAnr(traceText: String): List<Exc> {
        val frames = ArrayList<Frame>()
        var dentro = false
        for (line in traceText.lineSequence()) {
            if (line.startsWith("\"")) { if (dentro) break; dentro = line.startsWith("\"main\" prio="); continue }
            if (!dentro) continue
            val f = FRAME.find(line) ?: continue
            frames.add(Frame(f.groupValues[2], f.groupValues[1], f.groupValues[3].toIntOrNull()))
            if (frames.size >= 40) break
        }
        return if (frames.isEmpty()) emptyList() else listOf(Exc("ANR", frames))
    }

    /**
     * Lentidão: um evento SEM pilha, só números (quadro lento de agora e da versão anterior, em ms). O texto é fixo
     * ([kind]); nada vem do aparelho além dos números. Impressão = tipo + versão, para o Sentry juntar numa linha só.
     */
    fun slowEvent(eventId: String, whenMs: Long, release: String, device: String, android: String, p90Now: Int, p90Before: Int): JSONObject =
        JSONObject()
            .put("event_id", eventId)
            .put("timestamp", whenMs / 1000.0)
            .put("platform", "java")
            .put("level", "warning")
            .put("release", release)
            .put("sdk", JSONObject().put("name", "sofaly.tv.own").put("version", "1"))
            .put("message", JSONObject().put("formatted", "Slow frames after update"))
            .put("fingerprint", JSONArray().put("slow-frames").put(release))
            .put("tags", JSONObject().put("device", device).put("android", android)
                .put("p90_ms", p90Now.toString()).put("p90_before_ms", p90Before.toString()))

    /** Mesma queda = mesma impressão: tipo da causa mais funda + as 3 primeiras linhas de código dela. Sem mensagem. */
    fun fingerprint(chain: List<Exc>): String {
        val root = chain.lastOrNull() ?: return "vazio"
        val txt = root.type + root.frames.take(3).joinToString("|") { it.module + "." + it.function }
        return MessageDigest.getInstance("SHA-1").digest(txt.toByteArray()).joinToString("") { "%02x".format(it) }.take(16)
    }

    /** O evento (JSON do Sentry). [eventId] = 32 hexadecimais. Ordem do Sentry: da causa mais funda para a de cima. */
    fun event(eventId: String, whenMs: Long, release: String, device: String, android: String, chain: List<Exc>, fatal: Boolean): JSONObject {
        val values = JSONArray()
        for (e in chain.asReversed()) {
            val fr = JSONArray()
            // O Sentry quer a chamada mais antiga primeiro; a pilha do Java vem da mais recente.
            for (f in e.frames.take(60).asReversed()) fr.put(JSONObject().put("function", f.function).put("module", f.module)
                .apply { f.lineno?.let { put("lineno", it) } })
            values.put(JSONObject().put("type", e.type.substringAfterLast('.')).put("module", e.type.substringBeforeLast('.', ""))
                .put("stacktrace", JSONObject().put("frames", fr)))
        }
        return JSONObject()
            .put("event_id", eventId)
            .put("timestamp", whenMs / 1000.0)
            .put("platform", "java")
            .put("level", if (fatal) "fatal" else "error")
            .put("release", release)
            .put("sdk", JSONObject().put("name", "sofaly.tv.own").put("version", "1"))
            .put("exception", JSONObject().put("values", values))
            .put("fingerprint", JSONArray().put(fingerprint(chain)))
            .put("tags", JSONObject().put("device", device).put("android", android))
    }

    /** As 3 linhas do envelope. */
    fun envelope(dsn: Dsn, event: JSONObject, nowMs: Long): String {
        val head = JSONObject().put("event_id", event.getString("event_id")).put("sent_at", iso(nowMs))
        return head.toString() + "\n" + JSONObject().put("type", "event").toString() + "\n" + event.toString() + "\n"
    }

    private fun iso(ms: Long) = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US)
        .apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(java.util.Date(ms))

    /**
     * Teto na TV (a cota grátis é de 5.000 erros/mês para a conta toda): no máximo [PER_FINGERPRINT] iguais e [TOTAL]
     * ao todo por dia. [counts] = "impressão" -> quantos já foram hoje (a chave "*" é o total). Devolve true e conta.
     */
    const val PER_FINGERPRINT = 2
    const val TOTAL = 10
    /** Uma linha com o motivo do ciclo (log e tela): só números, nunca texto do erro. */
    fun summary(pending: Int, sent: Int, capped: Int, failure: String?): String = when {
        failure != null -> "$failure (na fila $pending, enviados $sent)"
        pending == 0 -> "nada na fila (queda nova da versão atual, ANR ou lentidão): nada a enviar"
        else -> "na fila $pending: enviados $sent, cortados pelo teto do dia $capped"
    }

    fun allow(counts: MutableMap<String, Int>, fingerprint: String): Boolean {
        if ((counts["*"] ?: 0) >= TOTAL || (counts[fingerprint] ?: 0) >= PER_FINGERPRINT) return false
        counts[fingerprint] = (counts[fingerprint] ?: 0) + 1
        counts["*"] = (counts["*"] ?: 0) + 1
        return true
    }

    /** O inverso de [allow]: o envio falhou, a vaga volta. Só a dele: os que já saíram hoje continuam contando no teto. */
    fun giveBack(counts: MutableMap<String, Int>, fingerprint: String) {
        for (k in listOf(fingerprint, "*")) {
            val n = (counts[k] ?: 0) - 1
            if (n > 0) counts[k] = n else counts.remove(k)
        }
    }
}
