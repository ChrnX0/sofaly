package br.paulo.tvlauncher.home

import android.content.Context
import android.graphics.PixelFormat
import android.os.Handler
import android.os.HandlerThread
import android.provider.Settings
import android.util.Log
import android.view.View
import android.view.WindowManager
import br.paulo.tvlauncher.observer.AfterFirstFrame
import br.paulo.tvlauncher.observer.StartupTrace
import br.paulo.tvlauncher.resources.R

/**
 * Cortina do boot (08/12/2026, reboots reais da Sala com a v491656): a HOME do Google desenha ~1,7 s depois de o nosso
 * processo nascer e fica na tela ~4 s, até o 1º quadro da nossa. Pedir a nossa HOME mais cedo não basta: o pedido leva
 * ~0,8 s no boot (system_server ocupado subindo processos) e o Android não dá janela inicial à 1ª tela de uma tarefa
 * HOME (a transição só fica pronta no 1º quadro, ~3,4 s depois do pedido). Então, no boot em que pedimos a HOME cedo,
 * uma janela por cima de tudo (sobreposição, já concedida pelo shell) cobre a tela com o fundo da nossa janela, sem
 * foco nem toque (as teclas seguem para quem está embaixo), e sai um pouco depois do 1º quadro da nossa HOME.
 * Thread própria com Looper: a fila principal está cheia no boot e a janela é dela até sair (addView/removeView na
 * mesma thread); a thread termina junto.
 */
object BootCurtain {
    private const val TAG = "TvLauncher.Cortina"
    /** Sem o 1º quadro da HOME até aqui (tela apagada, HOME que não abriu), a cortina sai do mesmo jeito. */
    const val TETO_MS = 12_000L
    /** Depois do 1º quadro: a transição de abertura da nossa tarefa (~0,5 s) ainda mostra a de baixo. */
    const val FOLGA_MS = 700L

    @Volatile private var mostrada = false

    fun show(ctx: Context) {
        val app = ctx.applicationContext
        if (mostrada || !Settings.canDrawOverlays(app)) return
        mostrada = true
        val fio = HandlerThread("cortina-boot").apply { start() }
        val h = Handler(fio.looper)
        h.post {
            val wm = app.getSystemService(WindowManager::class.java)
            val v = View(app).apply {
                setBackgroundColor(app.getColor(R.color.one_fundo))
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS   // o leitor não fala dela
            }
            try {
                wm.addView(v, params())
                StartupTrace.marcar("cortina_posta")
            } catch (e: Exception) {
                Log.w(TAG, "não pôs a cortina: $e")
                fio.quitSafely()
                return@post
            }
            AfterFirstFrame.run(TETO_MS) {
                h.postDelayed({
                    try { wm.removeView(v) } catch (e: Exception) { Log.w(TAG, "não tirou a cortina: $e") }
                    StartupTrace.marcar("cortina_tirada")
                    fio.quitSafely()
                }, FOLGA_MS)
            }
        }
    }

    /** A janela: tela cheia, opaca, por cima das telas, sem foco nem toque e sem animação de entrada (BootCurtainTest). */
    fun params() = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.OPAQUE,
    ).apply {
        title = "SofalyBootCurtain"
        windowAnimations = 0
    }
}
