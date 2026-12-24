package br.paulo.tvlauncher

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings

/**
 * Pedir permissão ao Android sem deixar o OK mudo (24/12/2026). Depois de negada duas vezes, o Android responde "não" sozinho,
 * sem mostrar pergunta: a linha "dar permissão" das Boas-vindas e das Configurações parecia quebrada. Aí a única saída é a
 * tela de detalhes do app, e é ela que abre.
 *
 * "Negada de vez" não tem consulta própria: `shouldShowRequestPermissionRationale` diz false tanto antes da 1ª pergunta
 * quanto depois da última. Por isso guardamos, por permissão, que ela já foi negada uma vez NESTA instalação (pelo
 * firstInstallTime: as prefs vão no backup, e numa TV restaurada ninguém negou nada). Mesma regra da tela do áudio Bluetooth.
 */
object PermissionAsk {
    private const val PREFS = "permission_ask"
    private const val FINE = android.Manifest.permission.ACCESS_FINE_LOCATION
    private const val COARSE = android.Manifest.permission.ACCESS_COARSE_LOCATION

    /** Pede [missing]; true = o Android vai perguntar, false = todas negadas de vez, abriu os detalhes do app. */
    fun ask(a: Activity, missing: Array<String>, code: Int): Boolean {
        remember(a, missing)
        val askable = missing.any { a.shouldShowRequestPermissionRationale(it) || !deniedBefore(a, it) }
        if (askable) {
            // Do Android 12 em diante a localização exata só pode ser pedida JUNTO com a aproximada: sozinha, o sistema pode
            // ignorar o pedido inteiro, sem perguntar nada (developer.android.com, "User can grant only approximate location").
            val all = if (FINE in missing && COARSE !in missing) missing + COARSE else missing
            a.requestPermissions(all, code)
            return true
        }
        AbrirOuAvisar.tela(a, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", a.packageName, null)))
        return false
    }

    /** Chame no onRequestPermissionsResult: é logo depois da 1ª negativa que o Android conta que ela aconteceu. */
    fun answered(a: Activity, asked: Array<out String>) = remember(a, asked)

    private fun remember(a: Activity, permissions: Array<out String>) {
        val denied = permissions.filter { a.shouldShowRequestPermissionRationale(it) }
        if (denied.isEmpty()) return
        prefs(a).edit().apply { denied.forEach { putLong(it, installed(a)) } }.apply()
    }

    private fun deniedBefore(c: Context, permission: String): Boolean =
        prefs(c).getLong(permission, 0L).let { it != 0L && it == installed(c) }

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun installed(c: Context): Long = c.packageManager.getPackageInfo(c.packageName, 0).firstInstallTime
}
