package br.paulo.tvlauncher

import android.content.Context
import android.provider.Settings

/**
 * Apps que o launcher NUNCA oculta nem desinstala, porque sem eles a TV quebra ou o painel some (era o
 * `PainelApps.protegido` e a lista do `MenuApp`; desceram para o :system na refatoração G, 01/12/2026, para o
 * armazenamento, o "abre só quando chamado" e a limpeza perguntarem sem depender do :app).
 */
object ProtectedApps {
    /**
     * O próprio launcher (HOME + Device Owner), o sistema, as Configurações, o instalador e o controle de permissões, o
     * launcher do Google (o Gemini, a página de filme e o painel do Google dependem dele, ver Config.APPS_OCULTAR) e os
     * serviços do Google. `MenuApp.PROTEGIDOS_FIXOS` aponta para cá.
     */
    val FIXED: Set<String> = setOf(
        AppIdentity.NEW_PACKAGE, AppIdentity.LEGACY_PACKAGE, "android", "com.android.systemui", "com.android.tv.settings", "com.android.settings",
        "com.android.packageinstaller", "com.google.android.packageinstaller",
        "com.android.permissioncontroller", "com.google.android.permissioncontroller",
        "com.google.android.apps.tv.launcherx", "com.google.android.gms", "com.google.android.gsf",
        "com.android.providers.settings", "com.android.shell",
    )

    /** [FIXED], este app e mais dois que mudam em tempo de execução: o app da VPN sempre ativa e o teclado ativo. */
    fun isProtected(ctx: Context, pkg: String): Boolean {
        if (pkg in FIXED || pkg == ctx.packageName) return true
        if (pkg == TvOwner.pinnedVpn(ctx)) return true   // a VPN sempre ativa de fato (a da casa, HomeVpn, ou outra)
        // Teclado ativo: "pacote/.Classe". Ocultar o teclado deixaria a TV sem como digitar.
        val teclado = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
        return teclado != null && teclado.substringBefore('/') == pkg
    }
}
