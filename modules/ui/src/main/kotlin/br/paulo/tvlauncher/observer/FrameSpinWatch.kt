package br.paulo.tvlauncher.observer

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.ViewTreeObserver
import br.paulo.tvlauncher.Fundo
import java.lang.ref.WeakReference

/**
 * Quadros pedidos sem nada mudar na tela (lição da caça #996, 02/12/2026). Uma animação presa (AnimatorSet esperando um
 * filho que o coletor levou) pede um quadro a cada vsync pelo resto do processo, sem desenhar nada. No autoexame, por 3 s,
 * contamos as batidas do vsync que chegam ao fio principal e os desenhos da tela nossa que está na frente (nenhum, se
 * outro app está na frente). Muitas batidas e quase nenhum desenho = animação sem fim. Só anota, em sombra, com os números.
 */
object FrameSpinWatch {
    private const val JANELA_MS = 3_000L
    @Volatile private var tela: WeakReference<Activity>? = null
    @Volatile private var medindo = false
    @Volatile private var instalado = false

    fun instalar(app: Application) {
        if (instalado) return
        instalado = true
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(a: Activity) { tela = WeakReference(a) }
            override fun onActivityPaused(a: Activity) { if (tela?.get() === a) tela = null }
            override fun onActivityCreated(a: Activity, s: Bundle?) {}
            override fun onActivityStarted(a: Activity) {}
            override fun onActivityStopped(a: Activity) {}
            override fun onActivitySaveInstanceState(a: Activity, s: Bundle) {}
            // Outra lição da caça (#992): tela recriada por mudança de configuração (controle que desconecta, por exemplo).
            override fun onActivityDestroyed(a: Activity) {
                if (!a.isChangingConfigurations) return
                val nome = a.javaClass.simpleName; val app = a.applicationContext
                Fundo.rodar("sofy-recriada") { SofyLessonsTv.note(app, SofyLessons.Lesson.SCREEN_RECREATED, nome) }
            }
        })
    }

    /** Mede uma janela de 3 s no fio principal (qualquer fio pode chamar). */
    fun medir(ctx: Context) {
        if (medindo) return
        medindo = true
        val app = ctx.applicationContext
        val principal = Looper.getMainLooper()
        val h = Handler(principal)
        h.post {
            var batidas = 0
            var desenhos = 0
            val decor = tela?.get()?.takeIf { !it.isFinishing }?.window?.peekDecorView()
            val ouvinte = ViewTreeObserver.OnDrawListener { desenhos++ }
            runCatching { decor?.viewTreeObserver?.addOnDrawListener(ouvinte) }
            // ">>>>> Dispatching to Handler (android.view.Choreographer$FrameHandler) ... FrameDisplayEventReceiver..."
            principal.setMessageLogging { s -> if (s.startsWith(">>>>>") && s.contains("FrameDisplayEventReceiver")) batidas++ }
            h.postDelayed({
                principal.setMessageLogging(null)
                runCatching { decor?.viewTreeObserver?.removeOnDrawListener(ouvinte) }
                medindo = false
                val detalhe = SofyLessons.frameSpin(batidas, desenhos, JANELA_MS) ?: return@postDelayed
                Fundo.rodar("sofy-quadros-vazios") { SofyLessonsTv.note(app, SofyLessons.Lesson.FRAMES_WITHOUT_DRAWING, detalhe) }
            }, JANELA_MS)
        }
    }
}
