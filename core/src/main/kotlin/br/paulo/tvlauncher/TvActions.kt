package br.paulo.tvlauncher

import android.content.Context
import androidx.annotation.VisibleForTesting

/**
 * Os efeitos do catálogo da IA (ComandosIa) que moram no :ui (refatoração G, 02/12/2026): timer de sono, película
 * âmbar, a Casa (Home Assistant) e o botão de plugin. O pedido (PedidoIa) chama por aqui para poder descer ao :system
 * sem enxergar o :ui; o LauncherApp liga o [actions] na partida (CoreHooks). Sem ligação nada acontece e o pedido
 * recebe um motivo, nunca o null de "feito".
 */
object TvActions {
    interface Actions {
        /** Timer de sono; [minutes] = 0 cancela. Null = feito; senão o motivo. */
        fun sleepTimer(ctx: Context, minutes: Int): String?
        /** Película âmbar agora, até a próxima virada do horário. Null = feito; senão o motivo. */
        fun nightFilter(ctx: Context, on: Boolean): String?
        /** A Casa (Home Assistant) tem endereço e token? */
        fun homeReady(ctx: Context): Boolean
        /** Aciona um aparelho da Casa. Devolve o texto do resultado e lança no erro (até 15 s: fora da thread da tela). */
        fun homeAction(ctx: Context, entity: String, action: String): String
        /** Aperta o botão de um plugin. False = não instalado, não liberado pelo dono ou fora do plano. */
        fun pluginButton(ctx: Context, pkg: String): Boolean
        /** Pausa o que o app [pkg] está tocando (hora de dormir). Nunca o som para dormir nem o de outro app. */
        fun pauseApp(ctx: Context, pkg: String)
    }

    @Volatile var actions: Actions? = null

    const val NOT_CONNECTED = "este recurso não está ligado nesta TV"

    fun sleepTimer(ctx: Context, minutes: Int): String? = reply(actions) { it.sleepTimer(ctx, minutes) }
    fun nightFilter(ctx: Context, on: Boolean): String? = reply(actions) { it.nightFilter(ctx, on) }
    fun homeReady(ctx: Context): Boolean = actions?.homeReady(ctx) ?: false
    fun homeAction(ctx: Context, entity: String, action: String): String =
        (actions ?: throw IllegalStateException(NOT_CONNECTED)).homeAction(ctx, entity, action)
    fun pluginButton(ctx: Context, pkg: String): Boolean = actions?.pluginButton(ctx, pkg) ?: false
    fun pauseApp(ctx: Context, pkg: String) { actions?.pauseApp(ctx, pkg) }

    /** O null do app quer dizer "feito": por isso aqui NUNCA `actions?.x() ?: motivo`, que trocaria o feito por um motivo. */
    @VisibleForTesting
    internal fun reply(a: Actions?, call: (Actions) -> String?): String? = if (a == null) NOT_CONNECTED else call(a)
}
