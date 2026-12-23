package br.paulo.tvlauncher.observer

import org.json.JSONArray
import org.json.JSONObject

/**
 * As últimas rodadas de quadros da HOME com as DUAS contagens, só para guardar (#714, 22/12/2026).
 *
 * Porquê: a régua de hoje conta o quadro que levou mais de 34 ms do começo ao fim. Com a fila de telas mais funda, um quadro
 * passa disso e chega na hora: na Sala, 102 de 120 quadros "lentos" e só 7 pulos de verdade. O Android sabe o prazo de cada
 * quadro (FrameMetrics.DEADLINE, Android 12+), mas ele sozinho também não separa: o ◀▶ normal perde 12% e uma rodada ruim, 10-18%.
 * Para quê: dias de uso real com as duas lado a lado, para escolher os limites novos por medida.
 * Como: DesempenhoTv põe uma linha por rodada (600 quadros); nada aqui decide alarme, movimento ou lição da Sofy.
 * Ler: `EXTRAS --es o rodadas`.
 */
object RoundLog {
    /** ~3 dias de uso pesado; uma rodada é ~70 bytes. */
    const val KEEP = 400

    /**
     * [slow] = acima da régua de hoje; [missed] = passou do prazo do Android (null antes do Android 12). [state]: "ok" ou por que a
     * rodada não vale como alarme (warm, no_aot, no_display, measuring). [test] = havia medida ou mudo de teste marcado: medida nossa, não uso da casa.
     */
    data class Round(val at: Long, val frames: Int, val slow: Int, val missed: Int?, val worstMs: Int, val issueUs: Int,
        val seconds: Int, val motion: String, val state: String, val test: Boolean)

    fun line(r: Round): String = listOf(r.at, r.frames, r.slow, r.missed ?: "-", r.worstMs, r.issueUs, r.seconds, r.motion, r.state,
        if (r.test) 1 else 0).joinToString("|")

    /** A linha estragada volta null e é pulada: perde uma rodada, não o registro. */
    fun parse(s: String): Round? {
        val p = s.split("|")
        if (p.size != 10) return null
        return Round(p[0].toLongOrNull() ?: return null, p[1].toIntOrNull() ?: return null, p[2].toIntOrNull() ?: return null,
            p[3].toIntOrNull(), p[4].toIntOrNull() ?: return null, p[5].toIntOrNull() ?: return null, p[6].toIntOrNull() ?: return null,
            p[7], p[8], p[9] == "1")
    }

    /** O texto guardado com a rodada nova no fim, só as últimas [KEEP]. */
    fun add(saved: String, r: Round): String =
        (saved.lines().filter { it.isNotBlank() } + line(r)).takeLast(KEEP).joinToString("\n")

    fun read(saved: String): List<Round> = saved.lines().mapNotNull { parse(it) }

    /** Da mais nova para a mais velha, em porcentagem com uma casa. */
    fun json(saved: String): JSONObject {
        val l = read(saved)
        fun pct(n: Int, total: Int) = if (total <= 0) 0.0 else Math.round(n * 1000.0 / total) / 10.0
        return JSONObject().put("total", l.size).put("rounds", JSONArray(l.asReversed().map { r ->
            JSONObject().put("at", r.at).put("frames", r.frames).put("seconds", r.seconds).put("slow_pct", pct(r.slow, r.frames))
                .put("missed_pct", r.missed?.let { pct(it, r.frames) } ?: JSONObject.NULL).put("worst_ms", r.worstMs)
                .put("issue_ms", r.issueUs / 100 / 10.0).put("motion", r.motion).put("state", r.state).put("test", r.test)
        }))
    }
}
