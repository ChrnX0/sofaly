package br.paulo.tvlauncher.panel

import android.content.Context
import android.content.pm.PackageManager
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
    /**
     * Quem lê um texto que cita apps (o resumo da semana, os avisos da Sofy, a mídia da ilha) sem ser o dono.
     * [shows] recebe os pacotes citados; null = informação antiga, sem pacote: só aparece se nada estiver escondido.
     */
    class Viewer(private val hidden: (String) -> Boolean, anyHidden: () -> Boolean) {
        private val anyHidden by lazy(anyHidden)
        fun shows(apps: List<String>?): Boolean = apps?.none(hidden) ?: !anyHidden
    }

    fun viewer(ctx: Context): Viewer = Viewer(rule(ctx)) {
        Organizacao.ocultos(ctx).isNotEmpty() || ctx.packageManager
            .getInstalledApplications(PackageManager.MATCH_UNINSTALLED_PACKAGES or PackageManager.MATCH_DISABLED_COMPONENTS)
            .any { TvOwner.isHidden(ctx, it.packageName) }
    }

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
}
