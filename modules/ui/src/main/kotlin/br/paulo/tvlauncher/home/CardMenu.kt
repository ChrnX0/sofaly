package br.paulo.tvlauncher.home

import android.content.Context
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.os.Process
import android.provider.Settings
import android.util.Log

/**
 * Bloco 4 do clone do Projectivy (26/11/2026): o que faltava no menu do card (segurar OK num app). O menu dele tem Abrir,
 * Atalhos, Reordenar, Abrir ao ligar e Detalhes; o resto (ocultar, trocar ícone, mover de categoria, desinstalar) o
 * nosso já tinha. Aqui ficam os dados (abrir ao ligar, trava por PIN, atalhos); as linhas do menu, que dependem da
 * HOME, estão em CardMenuOptions.kt e são montadas no menuAppCruz, ambos no :app.
 */
object CardMenu {
    private const val PREFS = "launch_on_boot"
    private const val KEY_APP = "app"
    private const val KEY_DONE = "done_boot"

    /** O app que abre sozinho quando a TV liga (só um, como no dele), ou null. */
    fun bootApp(ctx: Context): String? = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_APP, null)

    /** Liga/desliga o "Abrir ao ligar" de [pkg]. Ligar agora não abre já: o boot de agora conta como feito. */
    fun setBootApp(ctx: Context, pkg: String?) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_APP, pkg).putInt(KEY_DONE, bootCount(ctx)).apply()
    }

    // Controle parental do card (bloco 7, o "Parental control" dele): apps que só abrem com o PIN da TV.
    private const val LOCKS = "card_lock"
    fun locked(ctx: Context): Set<String> = ctx.getSharedPreferences(LOCKS, Context.MODE_PRIVATE).getStringSet("apps", null).orEmpty()
    fun isLocked(ctx: Context, pkg: String) = pkg in locked(ctx)
    fun setLocked(ctx: Context, pkg: String, on: Boolean) {
        val novo = locked(ctx).toMutableSet().apply { if (on) add(pkg) else remove(pkg) }
        ctx.getSharedPreferences(LOCKS, Context.MODE_PRIVATE).edit().putStringSet("apps", novo).apply()
    }

    // Ajustes do "Abrir ao ligar" (bloco 7): espera antes de abrir e abrir também ao acordar a TV. Em Extras.numero.
    const val KEY_DELAY = "boot_app_delay"
    const val KEY_WAKE = "boot_app_wake"
    val DELAYS_S = listOf(1, 3, 5, 10, 20)
    fun delayMs(ctx: Context) = delayMs(br.paulo.tvlauncher.settings.Extras.numero(ctx, KEY_DELAY, 0))
    fun delayMs(i: Int) = DELAYS_S.getOrElse(i) { 1 } * 1000L
    fun onWake(ctx: Context) = br.paulo.tvlauncher.settings.Extras.numero(ctx, KEY_WAKE, 0) == 1

    /** Número do boot (o Android conta cada vez que liga do zero); -1 se não der para ler. */
    private fun bootCount(ctx: Context): Int =
        runCatching { Settings.Global.getInt(ctx.contentResolver, Settings.Global.BOOT_COUNT) }.getOrDefault(-1)

    /** Regra pura: abre quando há app escolhido e este boot ainda não abriu (contagem conhecida e diferente). */
    fun shouldOpen(app: String?, count: Int, done: Int): Boolean = app != null && count >= 0 && count != done

    /** Na 1ª vez que a HOME aparece depois de ligar: devolve o app a abrir (e marca o boot como feito). */
    fun takeBootApp(ctx: Context): String? {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val app = p.getString(KEY_APP, null)
        val count = bootCount(ctx)
        if (!shouldOpen(app, count, p.getInt(KEY_DONE, -1))) return null
        p.edit().putInt(KEY_DONE, count).apply()
        return app
    }

    /** Atalhos que o app publica (os do launcher: estáticos, dinâmicos e fixados). Só a HOME padrão pode ler. */
    fun shortcuts(ctx: Context, pkg: String): List<ShortcutInfo> = runCatching {
        val la = ctx.getSystemService(LauncherApps::class.java)
        if (!la.hasShortcutHostPermission()) return@runCatching emptyList()
        val q = LauncherApps.ShortcutQuery().setPackage(pkg).setQueryFlags(
            LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED)
        la.getShortcuts(q, Process.myUserHandle()).orEmpty().filter { it.isEnabled }.sortedBy { it.rank }
    }.onFailure { Log.w("TvLauncher.Apps", "atalhos de $pkg: ${it.message}") }.getOrDefault(emptyList())

    fun openShortcut(ctx: Context, s: ShortcutInfo): Boolean = runCatching {
        ctx.getSystemService(LauncherApps::class.java).startShortcut(s, null, null); true
    }.getOrDefault(false)
}
