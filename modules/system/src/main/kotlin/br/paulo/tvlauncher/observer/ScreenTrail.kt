package br.paulo.tvlauncher.observer

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.os.SystemClock

/**
 * As últimas trocas de tela antes de uma queda (29/11/2026). Por quê: a queda "removeViewImmediate: not attached" num
 * relaunch local (recreate) voltou na 477886 mesmo com o SafeRecreate (#619), e a pilha é só do Android: não diz QUAL tela
 * foi recriada nem o que veio antes. Com a trilha no arquivo do [RegistroErros] (linha "Telas:"), a próxima queda diz.
 *
 * O que entra: nome curto da classe da tela (código, não dado da casa), o evento e quantos ms antes da queda. Nada mais.
 */
object ScreenTrail {
    const val MAX = 16
    private class Passo(val em: Long, val evento: String, val tela: String)
    private val passos = ArrayDeque<Passo>()

    /** Só letras, números e "_": o nome da classe nunca leva outra coisa para o arquivo (nem para o MCP). */
    fun limpo(nome: String) = nome.filter { it.isLetterOrDigit() || it == '_' }.take(48)

    @Synchronized
    fun marcar(evento: String, tela: String, agora: Long = SystemClock.uptimeMillis()) {
        passos.addLast(Passo(agora, limpo(evento), limpo(tela)))
        while (passos.size > MAX) passos.removeFirst()
    }

    /** "MainActivity resumed -5200; ExtrasActivity recreate -300" (mais antigo primeiro). Puro (ScreenTrailTest). */
    @Synchronized
    fun texto(agora: Long = SystemClock.uptimeMillis()): String =
        passos.joinToString("; ") { "${it.tela} ${it.evento} -${(agora - it.em).coerceAtLeast(0)}" }

    @Synchronized
    @androidx.annotation.VisibleForTesting
    fun limpar() = passos.clear()

    fun instalar(app: Application) {
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(a: Activity, s: Bundle?) = marcar(if (s == null) "created" else "recreated", a.javaClass.simpleName)
            override fun onActivityStarted(a: Activity) {}
            override fun onActivityResumed(a: Activity) = marcar("resumed", a.javaClass.simpleName)
            override fun onActivityPaused(a: Activity) = marcar("paused", a.javaClass.simpleName)
            override fun onActivityStopped(a: Activity) {}
            override fun onActivitySaveInstanceState(a: Activity, s: Bundle) {}
            override fun onActivityDestroyed(a: Activity) = marcar(if (a.isChangingConfigurations) "destroyed_cfg" else "destroyed", a.javaClass.simpleName)
        })
    }
}
