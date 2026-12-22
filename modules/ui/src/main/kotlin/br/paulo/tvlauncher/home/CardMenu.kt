package br.paulo.tvlauncher.home

import br.paulo.tvlauncher.safeSummary
import android.content.Context
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.os.Process
import android.util.Log
import br.paulo.tvlauncher.settings.Extras

/**
 * Bloco 4 do clone do Projectivy (26/11/2026): o que faltava no menu do card (segurar OK num app). O menu dele tem Abrir,
 * Atalhos, Reordenar, Abrir ao ligar e Detalhes; o resto (ocultar, trocar ícone, mover de categoria, desinstalar) o
 * nosso já tinha. Aqui ficam os dados (abrir ao ligar, que é a escolha do StartupApp, trava por PIN, atalhos); as
 * linhas do menu, que dependem da HOME, estão em CardMenuOptions.kt e são montadas no menuAppCruz, ambos no :app.
 */
object CardMenu {
    // "Abrir ao ligar" (caça 03/12/2026): era um segundo sistema, com prefs próprias (launch_on_boot) e espera/acordar
    // (boot_app_delay/boot_app_wake) que nada mais gravava desde que as Fileiras saíram (#837): abria sempre depois de
    // 1 s, só no boot do zero (raro no Chromecast) e não aparecia em Ajustes > Ao ligar a TV. Agora o card só liga e
    // desliga a MESMA escolha de lá (StartupApp): a espera, o "também ao acordar" e os freios (Cast, alarme) são os de lá.
    private const val LEGACY_PREFS = "launch_on_boot"
    private const val LEGACY_APP = "app"

    /** O app do card é o escolhido em "Ao ligar a TV" (do perfil ativo, ou o da TV). */
    fun isBootApp(ctx: Context, pkg: String): Boolean = StartupApp.choice(ctx) == pkg

    /**
     * Liga/desliga o "Abrir ao ligar" de [pkg] (null = volta à tela inicial). Grava onde a escolha que vale mora hoje:
     * se o perfil ativo tem a sua, muda a dele; senão, a da TV.
     */
    fun setBootApp(ctx: Context, pkg: String?) {
        StartupApp.setChoice(ctx, pkg ?: StartupApp.HOME, soPerfil = StartupApp.choiceForProfile(ctx) != null)
    }

    /**
     * Roda no início do processo: o app escolhido no sistema velho passa para "Ao ligar a TV", só se lá ainda estiver na
     * tela inicial (uma escolha feita nos Ajustes ganha). Depois a pref velha some, então rodar de novo não faz nada; uma
     * cópia de segurança antiga que a traga de volta é migrada no próximo início.
     */
    fun migrateLegacyBootApp(ctx: Context) {
        val p = ctx.getSharedPreferences(LEGACY_PREFS, Context.MODE_PRIVATE)
        if (p.all.isEmpty()) return
        val app = p.getString(LEGACY_APP, null)
        // Direto na chave da TV (sem Perfil.ativa): roda no onCreate do app, antes de qualquer tela.
        if (!app.isNullOrBlank() && StartupApp.choiceForTv(ctx) == StartupApp.HOME) Extras.definirTexto(ctx, StartupApp.KEY, app)
        p.edit().clear().apply()
        Extras.prefs(ctx).edit().remove("boot_app_delay").remove("boot_app_wake").apply()
    }

    // Controle parental do card (bloco 7, o "Parental control" dele): apps que só abrem com o PIN da TV.
    private const val LOCKS = "card_lock"
    fun locked(ctx: Context): Set<String> = ctx.getSharedPreferences(LOCKS, Context.MODE_PRIVATE).getStringSet("apps", null).orEmpty()
    fun isLocked(ctx: Context, pkg: String) = pkg in locked(ctx)
    fun setLocked(ctx: Context, pkg: String, on: Boolean) {
        val novo = locked(ctx).toMutableSet().apply { if (on) add(pkg) else remove(pkg) }
        ctx.getSharedPreferences(LOCKS, Context.MODE_PRIVATE).edit().putStringSet("apps", novo).apply()
    }

    /** Atalhos que o app publica (os do launcher: estáticos, dinâmicos e fixados). Só a HOME padrão pode ler. */
    fun shortcuts(ctx: Context, pkg: String): List<ShortcutInfo> = runCatching {
        val la = ctx.getSystemService(LauncherApps::class.java)
        if (!la.hasShortcutHostPermission()) return@runCatching emptyList()
        val q = LauncherApps.ShortcutQuery().setPackage(pkg).setQueryFlags(
            LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED)
        la.getShortcuts(q, Process.myUserHandle()).orEmpty().filter { it.isEnabled }.sortedBy { it.rank }
    }.onFailure { Log.w("TvLauncher.Apps", "atalhos de $pkg: ${it.safeSummary()}") }.getOrDefault(emptyList())

    fun openShortcut(ctx: Context, s: ShortcutInfo): Boolean = runCatching {
        ctx.getSystemService(LauncherApps::class.java).startShortcut(s, null, null); true
    }.getOrDefault(false)
}
