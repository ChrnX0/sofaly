package br.paulo.tvlauncher.observer

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.TvAccessibility
import br.paulo.tvlauncher.privilege.JanelaNaFrente
import br.paulo.tvlauncher.observer.SofyRepair.Need
import br.paulo.tvlauncher.observer.SofyRepair.Signal
import br.paulo.tvlauncher.observer.SofyRepair.Tool
import br.paulo.tvlauncher.observer.SofyRepair.Type
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * O registro de casos de [SofyRepair] (refatoração G, 01/12/2026: separado da batida, que mora no :app em SofyRepairBeat).
 * Aqui fica o que qualquer parte do Sofaly usa para contar "deu errado": [signal], [expect], [expectApp], [expectScreen],
 * os casos guardados ([cases]), os registros de como reler um dado ou desligar uma função ([refreshers], [switches]) e o
 * relatório ([reportJson]). Mesmas prefs ("sofy_repair") e mesmo comportamento de antes; a batida lê e grava por aqui.
 */
object SofyRepairTv {
    private const val TAG = "TvLauncher.SofyRepair"
    const val PREFS = "sofy_repair"
    private val main = Handler(Looper.getMainLooper())

    fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Caso novo: a rede de Sofys tira a foto do estado em faixas (SofyFleetTv.snapshot, no :app; ligado no CoreHooks). */
    @Volatile var onNewCase: (ctx: Context, key: String) -> Unit = { _, _ -> }

    // ---------------------------------------------------------------- registros (B: cada parte declara)

    /** Como reler um dado ("data:<nome>") do zero. Quem tem cache registra aqui. */
    val refreshers = ConcurrentHashMap<String, (Context) -> Unit>()
    /** Como desligar uma função que quebrou ("feature:<nome>" / "tile:<id>"). Devolve true se desligou. */
    val switches = ConcurrentHashMap<String, (Context) -> Boolean>()

    // ---------------------------------------------------------------- porta 3: sinal direto e ação sem efeito

    fun signal(ctx: Context, type: Type, subject: String, detail: String = "", needs: Set<Need> = emptySet()) {
        val app = ctx.applicationContext
        Fundo.rodar("sofy-sinal") { runCatching { add(app, Signal(type, subject, System.currentTimeMillis(), detail.take(120), needs)) } }
    }

    /**
     * Ação sem efeito: quem dispara uma ação diz o que devia ser verdade [afterMs] depois. Se [worked] der false, vira
     * sinal NO_EFFECT com as dependências declaradas, e o conserto vai direto na causa.
     */
    fun expect(ctx: Context, subject: String, needs: Set<Need> = emptySet(), afterMs: Long = 4_000, worked: () -> Boolean) {
        val app = ctx.applicationContext
        main.postDelayed({
            Fundo.rodar("sofy-efeito") {
                val ok = runCatching { worked() }.getOrDefault(true)
                if (!ok) add(app, Signal(Type.NO_EFFECT, subject, System.currentTimeMillis(), needs = needs))
            }
        }, afterMs)
    }

    /**
     * Abri o app [pkg]: em [afterMs] ele tem que ter aparecido. Só confere com a acessibilidade ligada (é ela que vê a
     * tela; sem ela não há como saber e é melhor não acusar). Assunto "app:<pacote>" (as ferramentas de app entram).
     */
    fun expectApp(ctx: Context, pkg: String, afterMs: Long = 8_000) {
        if (pkg.isBlank() || TvAccessibility.service == null) return
        val at = System.currentTimeMillis()
        expect(ctx, "app:$pkg", emptySet(), afterMs) { TvAccessibility.service == null || (JanelaNaFrente.vistoEm[pkg] ?: 0L) >= at - 500 }
    }

    /** Abri uma tela (nossa ou do sistema) pelo [intent]: em [afterMs] o pacote dela tem que ter aparecido. */
    fun expectScreen(ctx: Context, subject: String, intent: android.content.Intent, needs: Set<Need> = emptySet(), afterMs: Long = 6_000) {
        if (TvAccessibility.service == null) return
        val pkg = intent.component?.packageName ?: runCatching { ctx.packageManager.resolveActivity(intent, 0)?.activityInfo?.packageName }.getOrNull() ?: return
        val at = System.currentTimeMillis()
        expect(ctx, subject, needs, afterMs) { TvAccessibility.service == null || (JanelaNaFrente.vistoEm[pkg] ?: 0L) >= at - 500 }
    }

    // ---------------------------------------------------------------- estado

    @Synchronized fun add(app: Context, s: Signal) {
        val ev = SofyBusTv.events(app)
        val antes = SofyBus.around(ev, s.at - 10 * 60_000L, s.at).filter { it.ok }.takeLast(6).map { "${it.key}${if (it.detail.isEmpty()) "" else "(${it.detail})"}" }
        val before = loadCases(app)
        val novo = before.none { it.key == SofyRepair.key(s.type, s.subject) && it.state == SofyRepair.State.OPEN }
        saveCases(app, SofyRepair.onSignal(before, s, antes))
        if (novo) {
            Log.i(TAG, "caso: ${s.type} ${s.subject} ${s.detail}")
            ObserverStore.logShadow(app, "repair_case", "${s.type.name} ${s.subject} ${s.detail}".trim())
            runCatching { onNewCase(app, SofyRepair.key(s.type, s.subject)) }   // rede de Sofys: estado em faixas
        }
    }

    /** Os casos guardados (para a rede de Sofys, [SofyFleetTv]). */
    fun cases(ctx: Context): List<SofyRepair.Case> = loadCases(ctx)

    fun loadCases(ctx: Context): List<SofyRepair.Case> = runCatching {
        val a = JSONArray(prefs(ctx).getString("cases", "[]"))
        (0 until a.length()).mapNotNull { i -> caseOf(a.getJSONObject(i)) }
    }.getOrDefault(emptyList())

    fun saveCases(ctx: Context, cs: List<SofyRepair.Case>) =
        prefs(ctx).edit().putString("cases", JSONArray().apply { cs.takeLast(60).forEach { put(json(it)) } }.toString()).apply()

    fun json(c: SofyRepair.Case): JSONObject = JSONObject()
        .put("type", c.type.name).put("subject", c.subject).put("first", c.firstAt).put("last", c.lastAt).put("count", c.count)
        .put("state", c.state.name).put("detail", c.detail)
        .put("needs", JSONArray(c.needs.map { it.name })).put("context", JSONArray(c.context)).put("ai", JSONArray(c.aiPlan.map { it.name }))
        .put("banned", JSONObject().apply { c.banned.forEach { (t, at) -> put(t.name, at) } })
        .put("tried", JSONArray().apply { c.tried.forEach { put(JSONObject().put("tool", it.tool.name).put("at", it.at).put("result", it.result.name)) } })

    fun caseOf(o: JSONObject): SofyRepair.Case? {
        val type = Type.entries.firstOrNull { it.name == o.optString("type") } ?: return null
        val subject = o.optString("subject").ifEmpty { return null }
        fun strings(k: String) = o.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
        val tried = o.optJSONArray("tried")?.let { a ->
            (0 until a.length()).mapNotNull { i ->
                val t = a.getJSONObject(i)
                val tool = Tool.entries.firstOrNull { it.name == t.optString("tool") } ?: return@mapNotNull null
                val r = SofyRepair.Result.entries.firstOrNull { it.name == t.optString("result") } ?: SofyRepair.Result.FAILED
                SofyRepair.Attempt(tool, t.optLong("at"), r)
            }
        }.orEmpty()
        return SofyRepair.Case(
            SofyRepair.key(type, subject), type, subject,
            strings("needs").mapNotNull { n -> Need.entries.firstOrNull { it.name == n } }.toSet(),
            o.optLong("first"), o.optLong("last"), o.optInt("count", 1), tried,
            SofyRepair.State.entries.firstOrNull { it.name == o.optString("state") } ?: SofyRepair.State.OPEN,
            strings("context"), strings("ai").mapNotNull { n -> Tool.entries.firstOrNull { it.name == n } }, o.optString("detail"),
            o.optJSONObject("banned")?.let { b -> b.keys().asSequence().mapNotNull { k -> Tool.entries.firstOrNull { it.name == k }?.let { it to b.optLong(k) } }.toMap() }.orEmpty(),
        )
    }

    /** Para o relatório (painel e MCP): os casos e o que ela aprendeu. */
    fun reportJson(ctx: Context): JSONObject = JSONObject()
        .put("cases", JSONArray().apply { loadCases(ctx).forEach { put(json(it)) } })
        .put("learned", JSONObject(prefs(ctx).getString("learned", "{}") ?: "{}"))
        .put("ai", runCatching { SofyAi.json(ctx) }.getOrNull() ?: JSONObject())
        .put("waiting", JSONObject().apply { prefs(ctx).all.forEach { (k, v) -> if (k.startsWith("wait:")) put(k.removePrefix("wait:"), v.toString()) } })   // sem a chave (SofyAi.json não a põe)
}
