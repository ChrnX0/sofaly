package br.paulo.tvlauncher.panel

import android.content.Context
import br.paulo.tvlauncher.TvOwner
import br.paulo.tvlauncher.home.Organizacao
import br.paulo.tvlauncher.optText
import org.json.JSONArray
import org.json.JSONObject

/**
 * App que o dono escondeu não existe para a família nem para o convidado. Quem decide é o servidor, não a página: a lista,
 * o ícone, a ficha, abrir, o tempo de uso, o que está na tela e o que está tocando passam todos por aqui. O dono vê tudo,
 * com a marca de oculto, para poder mostrar de volta.
 */
object HiddenApps {
    /** Escondido = tirado da tela inicial, ou ocultado/congelado pelo Android. */
    fun rule(ctx: Context): (String) -> Boolean {
        val offHome = Organizacao.ocultos(ctx)
        return { it in offHome || TvOwner.isHidden(ctx, it) }
    }

    fun canSee(role: PapeisPainel.Papel, pkg: String, hidden: (String) -> Boolean): Boolean =
        role == PapeisPainel.Papel.DONO || !hidden(pkg)

    /** O app que o pedido nomeia: /api/apps/<pacote>/<ação>, ou o "app:<pacote>" do abrir do Hoje na TV. */
    fun appIn(path: String, todayId: String?): String? = when {
        path.startsWith("/api/apps/") -> path.removePrefix("/api/apps/").split('/').takeIf { it.size == 2 }?.first()
        path == "/api/today/open" -> todayId?.takeIf { it.startsWith("app:") }?.removePrefix("app:")
        else -> null
    }

    /** A lista de /api/apps (itens com "pacote"). */
    fun list(role: PapeisPainel.Papel, apps: JSONArray, hidden: (String) -> Boolean): JSONArray =
        if (role == PapeisPainel.Papel.DONO) apps
        else JSONArray().also { out ->
            for (i in 0 until apps.length()) apps.getJSONObject(i).let { if (canSee(role, it.optText("pacote"), hidden)) out.put(it) }
        }

    /** Os minutos de /api/uso (chave = pacote). */
    fun usage(role: PapeisPainel.Papel, minutes: JSONObject, hidden: (String) -> Boolean): JSONObject =
        if (role == PapeisPainel.Papel.DONO) minutes
        else JSONObject().also { out -> minutes.keys().forEach { if (canSee(role, it, hidden)) out.put(it, minutes.get(it)) } }

    /** O "tocando agora": de um app escondido, a resposta é a mesma de quando não toca nada. */
    fun playing(role: PapeisPainel.Papel, now: JSONObject, hidden: (String) -> Boolean): JSONObject {
        val pkg = now.optText("pacote")
        return if (pkg.isEmpty() || canSee(role, pkg, hidden)) now
        else JSONObject().put("ligado", true).put("nada", true)
    }

    /** Linhas da ilha que citam apps pelo nome sem dizer o pacote (mais usados da semana, avisos da Sofy): só o dono. */
    val ISLAND_OWNER_ONLY = setOf("resumo", "sofy")

    /** O "Hoje na TV" de quem não é o dono: sem as linhas acima e sem a mídia de app escondido. Muda [today] no lugar. */
    fun trimIsland(today: JSONObject, playingHidden: Boolean) {
        val island = today.optJSONObject("island") ?: return
        val items = island.optJSONArray("itens") ?: return
        val drop = if (playingHidden) ISLAND_OWNER_ONLY + "tocando" else ISLAND_OWNER_ONLY
        island.put("itens", JSONArray().also { out ->
            for (i in 0 until items.length()) items.getJSONObject(i).let { if (it.optText("tipo") !in drop) out.put(it) }
        })
    }
}
