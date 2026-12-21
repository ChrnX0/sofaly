package br.paulo.tvlauncher.observer

import android.content.Context
import android.util.Log
import br.paulo.tvlauncher.Fundo
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * O banco de prova da Sofy na TV (de volta em 10/12/2026, para comparar com o de 27/11): roda as tarefas de
 * [SofyBench] contra os modelos pedidos e grava UMA linha por chamada (só números e nomes, nunca texto de tela nem a
 * chave). Só por adb (`sofy_bench`), nunca sozinho. Cada chamada soma no gasto do mês e para aos 100% do teto em dólares.
 */
object SofyBenchTv {
    private const val TAG = "TvLauncher.SofyBench"
    private const val FILE = "sofy_bench.log"
    private const val PAUSA_MS = 700L

    @Volatile private var rodando: String? = null
    @Volatile private var parar = false
    @Volatile private var feitas = 0
    @Volatile private var total = 0

    /** As telas lidas por `screen_review --ez capture true` (nome → textos): o que a tarefa REAL manda aos modelos. */
    private val capturadas = ConcurrentHashMap<String, List<String>>()

    fun capture(screen: String, texts: List<String>) { capturadas[screen] = texts }

    fun status(): String = org.json.JSONObject().put("running", rodando ?: "").put("done", feitas).put("total", total)
        .put("captured", capturadas.size).toString()

    fun stop(): String { if (rodando == null) return "nada rodando"; parar = true; return "parando" }

    /** Até 150 linhas do arquivo a partir da [from]; a primeira linha diz quantas há. */
    fun dump(ctx: Context, from: Int): String {
        val f = File(ctx.applicationContext.noBackupFilesDir, FILE)
        if (!f.exists()) return "lines=0"
        val linhas = f.readLines()
        return "lines=${linhas.size}\n" + linhas.drop(from.coerceAtLeast(0)).take(150).joinToString("\n")
    }

    fun clear(ctx: Context): String { File(ctx.applicationContext.noBackupFilesDir, FILE).delete(); return "apagado" }

    fun start(ctx: Context, task: String, models: List<String>, reps: Int, effort: String): String {
        val app = ctx.applicationContext
        val t = when (task.lowercase()) {
            "repair" -> SofyBench.Task.REPAIR; "review" -> SofyBench.Task.REVIEW
            "second" -> SofyBench.Task.SECOND; "real" -> SofyBench.Task.REAL
            else -> return "task: repair|review|second|real"
        }
        if (models.isEmpty()) return "faltou --es models claude-haiku-5-5,claude-sonnet-5-5,..."
        if (rodando != null) return "já rodando: $rodando"
        if (SofyAi.settings(app) == null) return "sem a IA do dono configurada"
        if (t == SofyBench.Task.REAL && capturadas.isEmpty()) return "nenhuma tela capturada: rode screen_review --ez capture true antes"
        val r = reps.coerceIn(1, 20)
        val itens: Int = when (t) {
            SofyBench.Task.REPAIR -> SofyBench.REPAIR.size; SofyBench.Task.REVIEW -> SofyBench.REVIEW.size
            SofyBench.Task.SECOND -> SofyBench.SECOND.size; SofyBench.Task.REAL -> capturadas.size
        }
        rodando = "${t.name.lowercase()} x$r"; parar = false; feitas = 0; total = itens * models.size * r
        Fundo.rodar("sofy-banco") {
            try {
                for (rep in 1..r) {
                    // O primeiro modelo muda a cada repetição: nenhum fica sempre na hora mais quente do cache.
                    val ordem = models.indices.map { models[(it + rep - 1) % models.size] }
                    when (t) {
                        SofyBench.Task.REPAIR -> for (it in SofyBench.REPAIR) for (m in ordem) {
                            if (parar) return@rodar
                            val c = SofyAi.bench(app, m, SofyAiRules.SYSTEM, SofyAiRules.prompt(it.case), effort.ifEmpty { null })
                            grava(app, t, m, effort, it.id, rep, c, c?.let { c -> SofyBench.fmt(SofyBench.scoreRepair(it, c.text)) })
                        }
                        SofyBench.Task.REVIEW -> for (it in SofyBench.REVIEW) for (m in ordem) {
                            if (parar) return@rodar
                            val c = SofyAi.bench(app, m, SofyRules.SYSTEM, SofyRules.prompt(it.screen, it.texts, emptyList()), effort.ifEmpty { null })
                            grava(app, t, m, effort, it.id, rep, c, c?.let { c -> SofyBench.fmt(SofyBench.scoreReview(it.screen, it.texts, it.bad, c.text)) })
                        }
                        SofyBench.Task.SECOND -> for (it in SofyBench.SECOND) for (m in ordem) {
                            if (parar) return@rodar
                            val c = SofyAi.bench(app, m, SofyRules.SECOND_SYSTEM, SofyRules.secondPrompt(it.screen, it.texts, it.rules), effort.ifEmpty { null })
                            grava(app, t, m, effort, it.id, rep, c, c?.let { c -> SofyBench.fmt(SofyBench.scoreJudge(it, c.text)) })
                        }
                        SofyBench.Task.REAL -> {
                            val regras = SofyRulesTv.rules(app)
                            for ((tela, textos) in capturadas.entries.sortedBy { it.key }) for (m in ordem) {
                                if (parar) return@rodar
                                val c = SofyAi.bench(app, m, SofyRules.SYSTEM, SofyRules.prompt(tela, textos, regras), effort.ifEmpty { null })
                                val nota = c?.let { c -> SofyBench.fmt(SofyBench.scoreReview(tela, textos, null, c.text, regras)) }
                                val defeitos = c?.text?.let { x -> runCatching { SofyRules.parse(x, tela, textos, regras, 0).defects.joinToString(" | ") }.getOrDefault("") }.orEmpty()
                                grava(app, t, m, effort, tela, rep, c, nota, defeitos)
                            }
                        }
                    }
                }
            } finally {
                Log.i(TAG, "fim: $rodando, $feitas de $total chamadas")
                rodando = null
            }
        }
        return "começou: $rodando ($total chamadas)"
    }

    /** Uma linha por chamada; os defeitos achados (texto da tela) só no arquivo, nunca no logcat. */
    private fun grava(app: Context, t: SofyBench.Task, m: String, eff: String, item: String, rep: Int,
                      c: SofyAi.BenchCall?, nota: String?, extra: String = "") {
        val linha = if (c == null || nota == null) SofyBench.line(t, m, eff, item, rep, 0, 0, 0, 0, 0, "", "valid=0 err=config_or_budget")
        else SofyBench.line(t, m, eff, item, rep, c.http, c.ms, c.inTok, c.outTok, c.cacheRead, c.stop, nota)
        Log.i(TAG, linha)
        runCatching {
            File(app.noBackupFilesDir, FILE).appendText("${System.currentTimeMillis()} $linha" +
                (if (extra.isNotEmpty()) " defects=${extra.take(400)}" else "") + "\n")
        }
        feitas++
        Thread.sleep(PAUSA_MS)
    }
}
