package br.paulo.onetv.celular

import org.json.JSONObject

/**
 * A folha "Hoje na TV" do controle (proposta B, vieses 15/12/2026). Lógica pura (sem View), para o teste da JVM.
 *
 * Porquê: para saber o que dava para ver, a pessoa ligava a TV e procurava na HOME; o celular só mandava teclas.
 * Para quê: o resumo do dia (continuar, compromissos, apps, o aviso da ilha) fica na mão, e um toque abre na TV.
 * Como: lê GET /api/today da TV (a MESMA lista da HOME, com as travas de lá: controle parental, modo infantil, convidado)
 * e manda POST /api/today/open {id}. Os rótulos ficam aqui no celular; a TV só manda dados crus.
 */
data class TodayOnPhone(
    /** Avisos da ilha (o que importa agora: chuva, compromisso, o que toca). Só leitura. */
    val notes: List<String>,
    val resume: List<Item>,
    val agenda: List<Event>,
    val apps: List<Item>,
) {
    /** Uma linha que abre na TV: o id vai de volta igual em POST /api/today/open. */
    data class Item(val id: String, val title: String, val subtitle: String, val progress: Float?)

    /** Compromisso do dia: não abre nada, só informa. Horários em ms desde 1970. */
    data class Event(val title: String, val start: Long, val end: Long, val allDay: Boolean)

    /** Nada para mostrar: a folha diz "nada para hoje" em vez de abrir vazia. */
    val empty: Boolean get() = notes.isEmpty() && resume.isEmpty() && agenda.isEmpty() && apps.isEmpty()

    companion object {
        /** Teto por seção (Hick: lista curta se lê de relance; o resto está na TV). */
        const val MAX = 6

        private fun JSONObject.texto(chave: String): String = if (isNull(chave)) "" else optString(chave).trim()

        /** Nome falado de uma linha com progresso; o percentual vem no formato da língua do celular (sem texto novo). */
        fun spoken(label: String, progress: Float, percent: java.text.NumberFormat): String = "$label, ${percent.format(progress.toDouble())}"

        fun from(json: JSONObject?): TodayOnPhone? {
            if (json == null) return null
            fun itens(chave: String): List<Item> {
                val a = json.optJSONArray(chave) ?: return emptyList()
                return (0 until a.length()).mapNotNull { i ->
                    val o = a.optJSONObject(i) ?: return@mapNotNull null
                    val id = o.texto("id")
                    val titulo = o.texto("title")
                    if (id.isEmpty() || titulo.isEmpty()) return@mapNotNull null   // sem id não dá para abrir
                    // progress: 0..1; fora disso (ou ausente) a barra some.
                    val p = if (!o.isNull("progress")) o.optDouble("progress", Double.NaN).toFloat() else Float.NaN
                    Item(id, titulo, o.texto("subtitle"), p.takeIf { it.isFinite() && it > 0f }?.coerceAtMost(1f))
                }.take(MAX)
            }
            val agenda = json.optJSONArray("agenda")?.let { a ->
                (0 until a.length()).mapNotNull { i ->
                    val o = a.optJSONObject(i) ?: return@mapNotNull null
                    val t = o.texto("title")
                    if (t.isEmpty()) null else Event(t, o.optLong("start"), o.optLong("end"), o.optBoolean("allDay"))
                }.take(MAX)
            } ?: emptyList()
            val notas = json.optJSONObject("island")?.optJSONArray("itens")?.let { a ->
                (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.texto("texto")?.takeIf { it.isNotEmpty() } }
                    .distinct().take(3)
            } ?: emptyList()
            return TodayOnPhone(notas, itens("continue"), agenda, itens("apps"))
        }
    }
}
