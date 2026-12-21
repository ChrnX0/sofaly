package br.paulo.tvlauncher.network

import br.paulo.tvlauncher.optText
import org.json.JSONArray
import org.json.JSONTokener

/**
 * Cômodos da Casa (Home Assistant), lógica pura. Refatoração G (10/12/2026): era o CasaHA.lerAreas/agruparPorComodo
 * (o CasaHA mora no :ui, junto com a tela); desceu para o :core para o teste rodar sem montar a tela e para qualquer
 * módulo (painel, MCP) poder agrupar por cômodo sem enxergar o CasaHA. O CasaHA e a tela Casa chamam daqui.
 */
object HomeAssistantRooms {
    /** Resposta do template -> entity_id para nome do cômodo (só quem tem cômodo). Null se a resposta não for a lista. */
    fun readAreas(text: String): Map<String, String>? {
        val t = text.trim()
        // O HA responde o texto puro; se algum dia vier embrulhado como string JSON, desembrulha.
        val raw = if (t.startsWith("\"")) (try { JSONTokener(t).nextValue() as? String } catch (e: Exception) { null } ?: return null) else t
        val a = try { JSONArray(raw) } catch (e: Exception) { return null }
        val m = LinkedHashMap<String, String>()
        for (i in 0 until a.length()) {
            val pair = a.optJSONArray(i) ?: continue
            val id = pair.optText(0)
            if (!HomeAssistantRules.isValidId(id) || pair.isNull(1)) continue
            val area = pair.optText(1).trim().take(40)
            if (area.isNotEmpty()) m[id] = area
        }
        return m
    }

    /**
     * Agrupa por cômodo: cômodos em ordem alfabética (sem ligar para acento e maiúscula), dentro de cada um os aparelhos
     * antes das cenas e rotinas, e quem não tem cômodo por último, com nome null (a tela escreve "Sem cômodo").
     * Genérica no item ([id] diz o entity_id de cada um) para não depender da classe da tela.
     */
    fun <T> group(items: List<T>, areas: Map<String, String>, id: (T) -> String): List<Pair<String?, List<T>>> {
        val scene = { e: T -> id(e).substringBefore('.').let { it == "scene" || it == "script" } }
        val order = java.text.Collator.getInstance(java.util.Locale.ROOT).apply { strength = java.text.Collator.PRIMARY }
        val byArea = items.groupBy { areas[id(it)] }
        val names = byArea.keys.filterNotNull().sortedWith(order)
        return (names + listOf<String?>(null)).mapNotNull { n ->
            byArea[n]?.let { l -> n to (l.filter { !scene(it) } + l.filter(scene)) }
        }
    }
}
