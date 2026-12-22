package br.paulo.tvlauncher.observer

import br.paulo.tvlauncher.ClockAge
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

    // Telas destruídas que ainda estão na memória (02/12/2026, #1084: PlayerActivity, o host de widgets e o SomNoFone
    // seguravam a tela fechada por semanas). Só uma WeakReference por tela destruída: custo de uns bytes, nada de gc() forçado.
    private class Destruida(val nome: String, val em: Long, val ref: java.lang.ref.WeakReference<Any>)
    private val destruidas = ArrayDeque<Destruida>()
    const val MAX_DESTRUIDAS = 64
    const val IDADE_MIN_MS = 10 * 60_000L

    @Synchronized
    fun destruida(tela: Any, agora: Long = SystemClock.uptimeMillis()) {
        destruidas.addLast(Destruida(limpo(tela.javaClass.simpleName), agora, java.lang.ref.WeakReference(tela)))
        while (destruidas.size > MAX_DESTRUIDAS) destruidas.removeFirst()
    }

    /** Nome da tela -> quantas telas destruídas há mais de [IDADE_MIN_MS] ainda não foram liberadas. Solta as já liberadas. */
    @Synchronized
    fun presas(agora: Long = SystemClock.uptimeMillis()): Map<String, Int> {
        destruidas.removeAll { it.ref.get() == null }
        return destruidas.filter { ClockAge.of(it.em, agora) >= IDADE_MIN_MS }.groupingBy { it.nome }.eachCount()
    }

    @Synchronized
    @androidx.annotation.VisibleForTesting
    fun limparDestruidas() = destruidas.clear()

    // A tela deste processo que está retomada. Quem a lê é a conferência de telas (#2304).
    private var retomada: java.lang.ref.WeakReference<Activity>? = null

    /**
     * A classe da nossa tela que está NA FRENTE agora (retomada e com o foco), ou null. É a verdade de dentro do processo:
     * o JanelaNaFrente guarda o último evento de janela, que pode ser de outro app e ficar velho, porque abrir a HOME já
     * aberta não gera evento novo. Com diálogo por cima, a tela perde o foco e isto dá null.
     */
    fun emFoco(): String? = retomada?.get()?.takeIf { it.hasWindowFocus() }?.javaClass?.name

    /** A classe da nossa tela retomada, COM ou SEM foco, ou null. Retomada sem foco = outra janela está por cima. */
    fun retomadaClasse(): String? = retomada?.get()?.javaClass?.name

    fun instalar(app: Application) {
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(a: Activity, s: Bundle?) = marcar(if (s == null) "created" else "recreated", a.javaClass.simpleName)
            override fun onActivityStarted(a: Activity) {}
            override fun onActivityResumed(a: Activity) {
                retomada = java.lang.ref.WeakReference(a)
                marcar("resumed", a.javaClass.simpleName)
            }
            override fun onActivityPaused(a: Activity) {
                if (retomada?.get() === a) retomada = null
                marcar("paused", a.javaClass.simpleName)
            }
            override fun onActivityStopped(a: Activity) {}
            override fun onActivitySaveInstanceState(a: Activity, s: Bundle) {}
            override fun onActivityDestroyed(a: Activity) {
                marcar(if (a.isChangingConfigurations) "destroyed_cfg" else "destroyed", a.javaClass.simpleName)
                destruida(a)
            }
        })
    }
}
