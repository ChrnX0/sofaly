package br.paulo.tvlauncher.observer

import org.json.JSONArray
import org.json.JSONObject

/**
 * De onde vem a "memória de código" (04/12/2026, pedido do coordenador: o APK e o código pesam ~20-26 MB na Sala).
 * O `dumpsys meminfo` só dá o total por tipo (.dex mmap 13 MB, .so mmap 7 MB...) e o shell não lê o /proc/<pid>/smaps
 * de outro app. O próprio processo lê o dele: aqui o texto do smaps vira a soma por arquivo mapeado (dex, vdex, odex,
 * .so, apk, art), para saber QUAL arquivo pesa antes de mover qualquer biblioteca para outro lugar.
 * Puro (CodeMapsTest); quem lê o arquivo é o [LevezaTv] (`EXTRAS --es o leveza`, campo "codigo").
 */
object CodeMaps {
    /** Um arquivo mapeado: soma de todas as regiões dele, em KB. */
    data class Mapped(val path: String, val pssKb: Long, val privateCleanKb: Long, val privateDirtyKb: Long, val rssKb: Long)

    /** Tipos que contam como código no resumo do Android, pela extensão. */
    private val KINDS = listOf(".dex", ".vdex", ".odex", ".oat", ".art", ".so", ".apk", ".jar")

    /** O tipo do arquivo pelo fim do caminho (".so" também para "libx.so (deleted)"), ou null se não for código. */
    fun kind(path: String): String? {
        // dex lido para a memória pelo ART (o dex veio comprimido, ou é de outro lugar): região anônima com nome do dex
        if (path.startsWith("[anon:dalvik-") && ".dex" in path) return ".dex (anon)"
        val p = path.removeSuffix(" (deleted)")
        return KINDS.firstOrNull { p.endsWith(it) }
    }

    /**
     * Soma o smaps por arquivo. Cabeçalho de região: "início-fim perms offset dev inode [caminho]"; as linhas seguintes
     * ("Pss:  12 kB") somam na região de cima. Regiões sem arquivo ficam de fora (anônimas, [heap]), menos o dex que o ART pôs na memória.
     */
    fun parse(lines: Sequence<String>): List<Mapped> {
        class Acc { var pss = 0L; var clean = 0L; var dirty = 0L; var rss = 0L }
        val byPath = LinkedHashMap<String, Acc>()
        var current: Acc? = null
        for (raw in lines) {
            val line = raw.trimEnd()
            val head = HEADER.matchEntire(line)
            if (head != null) {
                val path = head.groupValues[1].trim()
                current = if (path.startsWith("/") || kind(path) != null) byPath.getOrPut(path) { Acc() } else null
                continue
            }
            val acc = current ?: continue
            val m = FIELD.matchEntire(line) ?: continue
            val kb = m.groupValues[2].toLong()
            when (m.groupValues[1]) {
                "Pss" -> acc.pss += kb
                "Rss" -> acc.rss += kb
                "Private_Clean" -> acc.clean += kb
                "Private_Dirty" -> acc.dirty += kb
            }
        }
        return byPath.map { (p, a) -> Mapped(p, a.pss, a.clean, a.dirty, a.rss) }
    }

    /** Tira o pedaço aleatório do caminho do app instalado (/data/app/~~x/pacote-y/) para o relatório ficar legível. */
    fun shortPath(path: String): String = APP_DIR.replace(path, "app/")

    /** O JSON do "codigo": total por tipo e os [top] arquivos de código com mais PSS. KB arredondados. */
    fun json(files: List<Mapped>, top: Int = 25): JSONObject {
        val code = files.filter { kind(it.path) != null }
        val kinds = JSONObject()
        for ((k, l) in code.groupBy { kind(it.path)!! }.toSortedMap())
            kinds.put(k, JSONObject().put("pssKb", l.sumOf { it.pssKb }).put("privadoLimpoKb", l.sumOf { it.privateCleanKb }))
        val list = JSONArray()
        for (f in code.sortedByDescending { it.pssKb }.take(top))
            list.put(JSONObject().put("arquivo", shortPath(f.path)).put("pssKb", f.pssKb).put("privadoLimpoKb", f.privateCleanKb)
                .put("privadoSujoKb", f.privateDirtyKb).put("rssKb", f.rssKb))
        return JSONObject().put("pssKb", code.sumOf { it.pssKb }).put("porTipo", kinds).put("arquivos", list)
    }

    private val HEADER = Regex("""^[0-9a-f]+-[0-9a-f]+\s+\S{4}\s+[0-9a-f]+\s+\S+\s+\d+\s*(.*)$""")
    private val FIELD = Regex("""^(\w+):\s+(\d+) kB$""")
    private val APP_DIR = Regex("""^/data/app/(~~[^/]+/)?[^/]+-[^/]+/""")
}
