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
 *
 * Reboot da v491728 (#1582, 08/12): posta depois das conferências do pedido cedo (dono, prefs, launcherx), a cortina
 * chegou em 2,34 s e o Google desenhou em 1,64 s: ~0,8 s de Google na tela. Agora ela começa no attachBaseContext do app
 * (antes dos ContentProviders e do onCreate) e decide sozinha, na thread dela: só a 1ª vez do processo em cada boot
 * (marca própria, sem disputar a do pedido cedo). As conferências continuam no pedido cedo; se ele desiste (HOME
 * devolvida ao Google, launcherx desligado, sem dono), chama [cancel] e a cortina sai.
 */
object BootCurtain {
    private const val TAG = "TvLauncher.Cortina"
    /** Sem o 1º quadro da HOME até aqui (tela apagada, HOME que não abriu), a cortina sai do mesmo jeito. */
    const val TETO_MS = 12_000L
    /** Depois do 1º quadro: a transição de abertura da nossa tarefa (~0,5 s) ainda mostra a de baixo. */
    const val FOLGA_MS = 700L

    private const val PREFS = "boot_cortina"
    private const val CHAVE_BOOT = "boot"

    @Volatile private var mostrada = false
    @Volatile private var cancelada = false
    @Volatile private var fila: Handler? = null

    /**
     * Começa a cortina (só pede a thread: o resto roda nela). [ctx] pode ser o contexto base do attachBaseContext, quando
     * o applicationContext ainda não existe.
     */
    fun show(ctx: Context) {
        if (mostrada) return
        mostrada = true
        val fio = HandlerThread("cortina-boot").apply { start() }
        val h = Handler(fio.looper)
        fila = h
        h.post {
            StartupTrace.marcar("cortina_inicio")
            if (cancelada || !Settings.canDrawOverlays(ctx) || !primeiraNoBoot(ctx)) { fio.quitSafely(); return@post }
            val wm = ctx.getSystemService(WindowManager::class.java)
            val v = View(ctx).apply {
                setBackgroundColor(ctx.getColor(R.color.one_fundo))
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
            val tirar: () -> Unit = {
                if (v.isAttachedToWindow) {
                    try { wm.removeView(v) } catch (e: Exception) { Log.w(TAG, "não tirou a cortina: $e") }
                    StartupTrace.marcar(if (cancelada) "cortina_cancelada" else "cortina_tirada")
                }
                fio.quitSafely()
            }
            if (cancelada) { tirar(); return@post }
            pendente = tirar
            AfterFirstFrame.run(TETO_MS) { h.postDelayed(tirar, FOLGA_MS) }
        }
    }

    @Volatile private var pendente: (() -> Unit)? = null

    /** O pedido cedo desistiu (a HOME não vai ser a nossa): a cortina sai já, ou nem entra. */
    fun cancel() {
        cancelada = true
        val h = fila ?: return
        h.post { pendente?.invoke() }
    }

    /** Só a 1ª abertura do processo em cada boot (um launcher que renasce no mesmo boot não cobre a tela de ninguém). */
    private fun primeiraNoBoot(ctx: Context): Boolean {
        val boot = try { Settings.Global.getInt(ctx.contentResolver, Settings.Global.BOOT_COUNT, -1) } catch (_: Exception) { -1 }
        if (boot < 0) return false
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (p.getInt(CHAVE_BOOT, -1) == boot) return false
        p.edit().putInt(CHAVE_BOOT, boot).apply()
        return true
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
