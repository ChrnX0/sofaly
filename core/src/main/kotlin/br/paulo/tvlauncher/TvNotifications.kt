package br.paulo.tvlauncher

import android.content.ComponentName
import android.content.Context

/**
 * O ouvinte de notificações visto de fora do app (refatoração G, 01/12/2026). O serviço (`OuvinteNotificacoes`) mora no
 * :app, porque está no manifesto; quem está nos módulos acha o componente pelo nome da classe
 * ([TvScreens.NOTIFICATION_LISTENER], conferido pelo TvScreensTest) e lê aqui se o Android o ligou.
 */
object TvNotifications {
    /** O Android ligou o ouvinte (o serviço grava ao conectar e ao desconectar; `OuvinteNotificacoes.conectado` lê daqui). */
    @Volatile var connected = false

    /** O componente do ouvinte: o mesmo de `ComponentName(ctx, OuvinteNotificacoes::class.java)`. */
    fun component(ctx: Context): ComponentName = ComponentName(ctx.packageName, className())

    /** O nome completo da classe do ouvinte, como o Android e o `cmd notification` esperam. */
    fun className(): String = TvScreens.className(TvScreens.NOTIFICATION_LISTENER)
}
