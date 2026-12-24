package br.paulo.tvlauncher.observer

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject

/**
 * A parte Android do revisor noturno ([SofyRules]). Chamado pela conferência das telas de madrugada, com a tela já lida
 * (os textos que a TV mostra de verdade): confere as regras aprendidas e, se o dono configurou uma IA e o teto do mês
 * deixa, pergunta a ela o que está errado e que regras novas valem. Uma pergunta por noite (uma tela por noite).
 * As regras ficam no prefs do conserto (são desta TV; não vão no backup).
 */
object SofyRulesTv {
    private const val TAG = "TvLauncher.SofyRegras"
    private const val PREFS = "sofy_repair"
    private const val KEY = "ai_rules"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Os textos do próprio app, na língua da TV: o que a IA pode ler como está ([SofyPrivacy]). Montado uma vez por língua. */
    @Volatile private var vocabulario: Pair<String, SofyPrivacy.Vocabulary>? = null
    private fun vocabulary(ctx: Context): SofyPrivacy.Vocabulary {
        val lang = ctx.resources.configuration.locales[0].toLanguageTag()
        vocabulario?.let { if (it.first == lang) return it.second }
        val todas = runCatching {
            br.paulo.tvlauncher.resources.R.string::class.java.fields.mapNotNull { f ->
                runCatching { ctx.getString(f.getInt(null)) }.getOrNull()
            }
        }.getOrDefault(emptyList())
        return SofyPrivacy.Vocabulary(todas).also { vocabulario = lang to it }
    }
    fun rules(ctx: Context) = SofyRules.fromJson(prefs(ctx).getString(KEY, null))

    /** "O que a Sofy sabe" (Brainstorm item 28): as regras que ela descobriu e ainda valem (ou estão à prova), e Esquecer. */
    fun liveCount(ctx: Context): Int = runCatching { rules(ctx).count { it.state != SofyRules.State.DROPPED } }.getOrDefault(0)
    @Synchronized fun forget(ctx: Context) { prefs(ctx).edit().remove(KEY).apply() }

    /** Rede: chamar fora da tela (já roda no Fundo da conferência). */
    fun onScreen(ctx: Context, screen: String, texts: List<String>, readAt: Long) {
        val app = ctx.applicationContext
        val before = rules(app)
        val (rules, broken) = SofyRules.evaluate(before, screen, texts)
        for ((r, v) in broken) {
            val why = "regra ${r.id} (${r.kind.name.lowercase()} ${r.pattern}) em $screen: \"${v.take(60)}\""
            Log.w(TAG, why)
            ObserverStore.logShadow(app, "self_defect", why)   // a tarefa diária abre a issue a partir daqui
            SofyRepairTv.signal(app, SofyRepair.Type.SCREEN_BROKEN, "rule:${r.id}", SofyPrivacy.line(v, vocabulary(app)).take(80))   // a ficha vai à IA: sem título nem nome
        }
        for (r in rules) before.firstOrNull { it.id == r.id }?.let { old ->
            if (old.state != r.state) ObserverStore.logShadow(app, "ai_rule_${r.state.name.lowercase()}", "${r.pattern} ($screen)" +
                if (r.state == SofyRules.State.DROPPED) ": alarme falso em \"${r.example}\"" else "")
        }
        var learned = emptyList<SofyRules.Rule>()
        if (SofyAi.configured(app) && texts.isNotEmpty()) {
            // Só o que é do app sai (04/12/2026): títulos da agenda, nomes de pessoas e de contatos viram "${SofyPrivacy.MASK}" antes do provedor.
            val seen = SofyPrivacy.mask(texts, vocabulary(app))
            val answer = SofyAi.ask(app, SofyRules.SYSTEM, SofyRules.prompt(screen, seen, rules,
                // A hora de quando a tela foi LIDA, não a de agora (#2248): se o minuto vira entre a leitura e o pedido, a IA
                // via o relógio da própria tela "um minuto atrasado" e abria caso de tela quebrada.
                SofyRules.clockAt(readAt)))
            val review = SofyRules.parse(answer, screen, seen, rules, System.currentTimeMillis())
            for (d in review.defects) {
                Log.w(TAG, "IA em $screen: $d")
                ObserverStore.logShadow(app, "self_defect", "IA viu em $screen: $d")
                SofyRepairTv.signal(app, SofyRepair.Type.SCREEN_BROKEN, "screen:$screen", ("IA: $d").take(120))
            }
            // Segunda opinião: só entra na sombra a regra com que OUTRA IA concorda (Paulo, 25/11/2026).
            val aceitas = if (review.rules.isEmpty()) emptyList()
                else SofyRules.agreed(SofyAi.second(app, SofyRules.SECOND_SYSTEM, SofyRules.secondPrompt(screen, seen, review.rules), SofyRules.secondSchema()), review.rules)
            for (r in review.rules - aceitas.toSet()) ObserverStore.logShadow(app, "ai_rule_rejected", "${r.kind.name} ${r.pattern} ($screen): a segunda IA não concordou")
            for (r in aceitas) ObserverStore.logShadow(app, "ai_rule_new", "${r.kind.name} ${r.pattern} ($screen): ${r.why}")
            learned = aceitas
            Log.i(TAG, "$screen: ${review.defects.size} defeitos, ${aceitas.size}/${review.rules.size} regras novas aceitas, ${rules.size} antes")
        }
        saveChecked(app, rules, learned)
    }

    /**
     * Junta a conferência com o que está guardado AGORA (24/12/2026): a resposta da IA leva segundos, e gravar a lista lida
     * antes dela apagava as regras de outras casas que chegaram no meio e trazia de volta as que o dono mandou esquecer.
     */
    @Synchronized private fun saveChecked(app: Context, checked: List<SofyRules.Rule>, learned: List<SofyRules.Rule>) {
        val byId = checked.associateBy { it.id }
        val now = rules(app).map { byId[it.id] ?: it }
        prefs(app).edit().putString(KEY, SofyRules.toJson(SofyRules.merge(now, learned))).apply()
    }

    /** Regras que vieram de outras casas: as que esta TV ainda não tem (nem derrubou) entram na sombra. */
    @Synchronized fun addFromCommunity(ctx: Context, incoming: List<SofyRules.Rule>): Int {
        val app = ctx.applicationContext
        val rules = rules(app)
        val news = incoming.filter { n -> rules.none { it.id == n.id } }.take(SofyRules.PER_NIGHT)
        if (news.isEmpty()) return 0
        for (r in news) ObserverStore.logShadow(app, "ai_rule_new", "${r.kind.name} ${r.pattern} (${r.screen}): ${r.why}")
        prefs(app).edit().putString(KEY, SofyRules.toJson(SofyRules.merge(rules, news))).apply()
        return news.size
    }

    fun json(ctx: Context): JSONObject {
        val rs = rules(ctx)
        return JSONObject().put("shadow", rs.count { it.state == SofyRules.State.SHADOW })
            .put("active", rs.count { it.state == SofyRules.State.ACTIVE }).put("dropped", rs.count { it.state == SofyRules.State.DROPPED })
            .put("rules", JSONArray(SofyRules.toJson(rs)))
    }
}
