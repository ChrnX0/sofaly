package br.paulo.tvlauncher

import android.content.Context
import android.content.Intent

/**
 * Consentimento do ouvinte de notificações (03/12/2026). O ouvinte lê as notificações de todos os apps (para o "Tocando
 * agora" dos outros apps e as notificações no descanso) e é ligado pelo shell próprio, sem a tela do Android. Por isso a
 * versão da Play só o liga depois de um aviso DENTRO do app, com ação afirmativa ([NotificacaoAvisoActivity]), como a
 * política de dados do usuário pede. Fora da Play nada muda: vale sempre.
 */
object NotificationConsent {
    private const val KEY = "notif_consent"

    /** Pode ligar o ouvinte? Fora da Play sempre; na Play, só depois do "Concordo". */
    fun given(ctx: Context): Boolean = !BuildConfig.PLAY || ctx.getSharedPreferences(Prefs.LAUNCHER, Context.MODE_PRIVATE).getBoolean(KEY, false)

    fun remember(ctx: Context) { ctx.getSharedPreferences(Prefs.LAUNCHER, Context.MODE_PRIVATE).edit().putBoolean(KEY, true).apply() }

    /** Abre o aviso. */
    fun ask(ctx: Context) {
        ctx.startActivity(Intent().setClassName(ctx.packageName, TvScreens.className(TvScreens.NOTIFICATION_DISCLOSURE)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
