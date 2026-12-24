package br.paulo.tvlauncher

import org.json.JSONArray
import org.json.JSONObject

/**
 * A fila dos avisos que chegaram com a tela apagada (24/12/2026). Porquê: guardava-se um só, e o "Aparelho novo na rede"
 * da madrugada apagava o recado que alguém da família tinha mandado antes. Como: uma lista curta, do mais antigo ao mais
 * novo; quem mostra um por vez quando a tela acende é o [AvisoTv]. Pura (KeptNoticesTest).
 */
object KeptNotices {
    /** Mais que isto seriam minutos de avisos seguidos ao ligar a TV; o que sai da fila continua na central de avisos. */
    const val MAX = 6

    /** [seenId]: recado da família que espera o "Vi" (FamiliaVistos); null = aviso comum. */
    data class Item(val title: String, val text: String, val seconds: Int, val sound: Boolean, val at: Long, val seenId: String?)

    /** Junta [novo]. O mesmo aviso repetido fica uma vez só; sem lugar, sai o comum mais antigo antes de um recado da família. */
    fun add(l: List<Item>, novo: Item): List<Item> {
        val r = (l.filterNot { it.title == novo.title && it.text == novo.text && it.seenId == novo.seenId } + novo).toMutableList()
        while (r.size > MAX) r.remove(r.dropLast(1).firstOrNull { it.seenId == null } ?: r.first())
        return r
    }

    fun read(json: String?): List<Item> = try {
        val a = JSONArray(json ?: "[]")
        (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map {
            Item(it.optText("title"), it.optText("text"), it.optInt("seconds", 60), it.optBoolean("sound", true), it.optLong("at"),
                it.optText("seen").ifEmpty { null })
        }
    } catch (e: org.json.JSONException) { emptyList() }

    fun write(l: List<Item>): String = JSONArray().apply {
        l.forEach { put(JSONObject().put("title", it.title).put("text", it.text).put("seconds", it.seconds).put("sound", it.sound).put("at", it.at).put("seen", it.seenId)) }
    }.toString()
}
