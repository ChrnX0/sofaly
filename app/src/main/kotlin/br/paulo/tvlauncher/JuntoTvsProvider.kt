package br.paulo.tvlauncher

import android.os.Bundle
import br.paulo.tvlauncher.network.EntreTvs
import org.json.JSONArray
import org.json.JSONObject

/**
 * Quem pode assistir junto, para o processo do player (JSON curto), lido por ContentResolver.call. Não exportado.
 * Quem pergunta: BetweenTvs.forTogether (:system), na autoridade BetweenTvs.authority.
 */
class JuntoTvsProvider : android.content.ContentProvider() {
    override fun onCreate() = true
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val ctx = context ?: return null
        return when (method) {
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
}
