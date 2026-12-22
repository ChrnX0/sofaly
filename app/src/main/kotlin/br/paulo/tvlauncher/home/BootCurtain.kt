package br.paulo.tvlauncher.home

import br.paulo.tvlauncher.safeSummary
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ApplicationInfo
import android.graphics.PixelFormat
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.view.Choreographer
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
 *
 * Mais 2 reboots da v491791 (08/12): do início da thread até a janela posta levou 0,63 / 0,95 / 1,09 s, e a folga sobre
 * a janela do Google oscilou de +1,03 s a -0,30 s (no 3º, a do Google chegou antes). A thread agora tem prioridade de
 * desenho urgente (no boot o processo inteiro disputa a CPU com o onCreate e os providers), a leitura da prefs começa
 * antes da conferência da sobreposição (o disco anda enquanto o binder responde) e marcas a cada passo mostram onde o
 * tempo vai (EXTRAS abertura: cortina_conferida, cortina_posta, cortina_desenhada).
 *
 * Reboot da v491867 (08/12 11:17): conferida -> posta levou 1,49 s e posta -> desenhada mais 0,55 s; a janela entrou
 * 0,09 s antes da do Google, mas o 1º quadro saiu ~0,2 s depois da transição dela. Uma janela sem pai herda a aceleração
 * por hardware do app (WindowManagerGlobal.addView), e o 1º quadro acelerado do processo sobe RenderThread e EGL no
 * meio do boot. Uma cor lisa não precisa disso: a vista da cortina usa um contexto que esconde a aceleração
 * ([semAceleracao]) e desenha em software (lockCanvas). Marcas novas (cortina_wm, cortina_vista) separam o addView.
 */
object BootCurtain {
    private const val TAG = "TvLauncher.Cortina"
    /** Sem o 1º quadro da HOME até aqui (tela apagada, HOME que não abriu), a cortina sai do mesmo jeito. */
    const val TETO_MS = 12_000L
    /** Depois do 1º quadro: a transição de abertura da nossa tarefa (~0,5 s) ainda mostra a de baixo. */
    const val FOLGA_MS = 700L

    /** Prioridade da thread da cortina: a de quem desenha a tela (BootCurtainTest). */
    const val PRIORIDADE = Process.THREAD_PRIORITY_URGENT_DISPLAY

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
        val fio = HandlerThread("cortina-boot", PRIORIDADE).apply { start() }
        val h = Handler(fio.looper)
        fila = h
        h.post {
            StartupTrace.marcar("cortina_inicio")
            // Abrir a prefs já começa a leitura do disco (thread do sistema) enquanto a sobreposição é conferida.
            val prefs = try { ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE) } catch (_: Exception) { null }
            if (cancelada || prefs == null || !Settings.canDrawOverlays(ctx) || !primeiraNoBoot(ctx, prefs)) { fio.quitSafely(); return@post }
            StartupTrace.marcar("cortina_conferida")
            val wm = ctx.getSystemService(WindowManager::class.java)
            StartupTrace.marcar("cortina_wm")
            val v = View(semAceleracao(ctx)).apply {
                setBackgroundColor(ctx.getColor(R.color.one_fundo))
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS   // o leitor não fala dela
            }
            StartupTrace.marcar("cortina_vista")
            try {
                wm.addView(v, params())
                StartupTrace.marcar("cortina_posta")
                // O 1º quadro sai no próximo vsync desta thread; o 2º callback já vem depois dele ter sido entregue.
                Choreographer.getInstance().postFrameCallback {
                    Choreographer.getInstance().postFrameCallback { StartupTrace.marcar("cortina_desenhada") }
                }
            } catch (e: Exception) {
                Log.w(TAG, "não pôs a cortina: ${e.safeSummary()}")
                fio.quitSafely()
                return@post
            }
            val tirar: () -> Unit = {
                if (v.isAttachedToWindow) {
                    try { wm.removeView(v) } catch (e: Exception) { Log.w(TAG, "não tirou a cortina: ${e.safeSummary()}") }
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

    /**
     * Contexto da vista da cortina: o mesmo, mas com o ApplicationInfo sem FLAG_HARDWARE_ACCELERATED. O addView de uma
     * janela sem pai liga a aceleração pelo app da vista; sem ela o ViewRootImpl desenha em software (sem RenderThread
     * nem EGL no boot). O resto do app segue acelerado: só esta vista vê a cópia.
     */
    fun semAceleracao(ctx: Context): Context = object : ContextWrapper(ctx) {
        private val info = ApplicationInfo(ctx.applicationInfo).apply {
            flags = flags and ApplicationInfo.FLAG_HARDWARE_ACCELERATED.inv()
        }
        override fun getApplicationInfo(): ApplicationInfo = info
    }

    /** Só a 1ª abertura do processo em cada boot (um launcher que renasce no mesmo boot não cobre a tela de ninguém). */
    private fun primeiraNoBoot(ctx: Context, p: android.content.SharedPreferences): Boolean {
        val boot = try { Settings.Global.getInt(ctx.contentResolver, Settings.Global.BOOT_COUNT, -1) } catch (_: Exception) { -1 }
        if (boot < 0) return false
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
