package br.paulo.tvlauncher

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle

/**
 * Abrir as Configurações de acessibilidade já no NOSSO serviço de teclas (caça 03/12/2026, revisão da Play: "Ligar o
 * serviço de teclas" abria a lista do topo e a pessoa tinha de achar "Sofaly" sozinha).
 *
 * - API 31+: a página do próprio serviço (ACCESSIBILITY_DETAILS_SETTINGS + EXTRA_COMPONENT_NAME), só quando o aparelho
 *   tem a tela e ela abre para nós. No Android de base ela pede OPEN_ACCESSIBILITY_DETAILS_SETTINGS (do sistema): aí
 *   resolve, mas daria SecurityException, então conferimos a permissão da Activity antes.
 * - Senão: a lista, com a chave do serviço nos extras ":settings:fragment_args_key" (muitos Androids rolam e destacam
 *   a linha). Extras que a tela não conhece são ignorados.
 *
 * Quem abre já tem try/catch (cai nas Configurações gerais): nada aqui lança.
 */
object AccessibilityPage {
    /** Settings.ACTION_ACCESSIBILITY_DETAILS_SETTINGS (API 31; fora do SDK público). */
    const val ACTION_DETAILS = "android.settings.ACCESSIBILITY_DETAILS_SETTINGS"
    /** Settings.ACTION_ACCESSIBILITY_SETTINGS. */
    const val ACTION_LIST = "android.settings.ACCESSIBILITY_SETTINGS"
    const val EXTRA_FRAGMENT_ARG_KEY = ":settings:fragment_args_key"
    const val EXTRA_SHOW_FRAGMENT_ARGS = ":settings:show_fragment_args"
    /** A primeira API com a página de um serviço só. */
    const val DETAILS_MIN_SDK = 31

    enum class Page { DETAILS, LIST }

    /** Puro: a página do serviço quando o aparelho a tem e ela abre para nós; senão a lista com destaque. */
    fun choose(sdk: Int, detailsOpens: Boolean): Page =
        if (sdk >= DETAILS_MIN_SDK && detailsOpens) Page.DETAILS else Page.LIST

    /**
     * Puro: "pacote/classe" do serviço (ComponentName.flattenToString), a chave da linha na lista do Android. O pacote
     * vem de `context.packageName` (nunca escrito à mão); a classe, do nome do código (AppIdentity).
     */
    fun serviceKey(packageName: String): String = "$packageName/${TvScreens.className(TvScreens.ACCESSIBILITY_SERVICE)}"

    /** A Intent certa para este aparelho (ver o topo). */
    fun intent(ctx: Context, sdk: Int = Build.VERSION.SDK_INT): Intent {
        val key = serviceKey(ctx.packageName)
        val details = Intent(ACTION_DETAILS).putExtra(Intent.EXTRA_COMPONENT_NAME, key)
        return when (choose(sdk, sdk >= DETAILS_MIN_SDK && opens(ctx, details))) {
            Page.DETAILS -> details
            Page.LIST -> listIntent(key)
        }
    }

    /** A lista de acessibilidade com o pedido de destaque da linha [key]. */
    fun listIntent(key: String): Intent = Intent(ACTION_LIST)
        .putExtra(EXTRA_FRAGMENT_ARG_KEY, key)
        .putExtra(EXTRA_SHOW_FRAGMENT_ARGS, Bundle().apply { putString(EXTRA_FRAGMENT_ARG_KEY, key) })

    // Existe uma Activity para [i] e ela não pede permissão que não temos (startActivity daria SecurityException).
    private fun opens(ctx: Context, i: Intent): Boolean = runCatching {
        val a = ctx.packageManager.resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo ?: return false
        val p = a.permission
        p == null || ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)
}
