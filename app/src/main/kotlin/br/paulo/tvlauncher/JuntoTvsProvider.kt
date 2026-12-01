package br.paulo.tvlauncher

import android.content.Context
import android.os.Bundle
import br.paulo.tvlauncher.network.EntreTvs
import org.json.JSONArray
import org.json.JSONObject

/** Lista das TVs da conta para o processo do player (JSON curto), lida por ContentResolver.call. Não exportado. */
class JuntoTvsProvider : android.content.ContentProvider() {
    override fun onCreate() = true
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val ctx = context ?: return null
        return when (method) {
            "tvs" -> Bundle().apply { putString("tvs", JSONArray(EntreTvs.outras(ctx).filter { it.online }.map { it.host }).toString()) }
            // Assistir junto: também as casas do relay, já com o nome para mostrar (o player não lê a lista delas).
            "junto" -> Bundle().apply {
                putString("tvs", JSONArray().apply {
                    EntreTvs.paraJunto(ctx).filter { it.online }.forEach { put(JSONObject().put("host", it.host).put("nome", EntreTvs.nome(ctx, it.host))) }
                }.toString())
            }
            else -> null
        }
    }
    override fun query(u: android.net.Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?) = null
    override fun getType(u: android.net.Uri): String? = null
    override fun insert(u: android.net.Uri, v: android.content.ContentValues?) = null
    override fun delete(u: android.net.Uri, s: String?, a: Array<out String>?) = 0
    override fun update(u: android.net.Uri, v: android.content.ContentValues?, s: String?, a: Array<out String>?) = 0

    companion object {
        fun autoridade(ctx: Context) = "${ctx.packageName}.juntotvs"
        /** Do processo do player: as TVs online da conta (bloqueia pouco: só lê memória do principal). */
        fun tvs(ctx: Context): List<String> = try {
            val b = ctx.contentResolver.call(android.net.Uri.parse("content://${autoridade(ctx)}"), "tvs", null, null)
            val a = JSONArray(b?.getString("tvs") ?: "[]")
            (0 until a.length()).map { a.getString(it) }
        } catch (_: Exception) { emptyList() }

        /** Do processo do player: (host, nome) de quem pode assistir junto, contando as casas do relay. */
        fun junto(ctx: Context): List<Pair<String, String>> = try {
            val b = ctx.contentResolver.call(android.net.Uri.parse("content://${autoridade(ctx)}"), "junto", null, null)
            val a = JSONArray(b?.getString("tvs") ?: "[]")
            (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { it.optString("host") to it.optString("nome") }
        } catch (_: Exception) { emptyList() }
    }
}
