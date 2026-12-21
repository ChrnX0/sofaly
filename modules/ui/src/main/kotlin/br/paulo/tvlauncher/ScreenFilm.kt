package br.paulo.tvlauncher

import android.accessibilityservice.AccessibilityService
import android.graphics.PixelFormat
import android.view.View
import android.view.WindowManager

/**
 * Película de tela cheia por cima de tudo, que não pega foco nem toque (a janela do serviço de acessibilidade, sem
 * permissão extra). Usada pelo Filtro noturno (tom quente) e pelo Sono suave (escurecer até dormir).
 *
 * Por quê: os dois tinham a mesma janela, o mesmo "pôr/trocar a cor/tirar" copiados linha a linha (simplificar,
 * 14/12/2026). Para quê: uma correção na janela (flags, erro ao adicionar) vale para os dois. Como: cada dono guarda a
 * SUA película; pôr de novo só troca a cor, sem outra janela.
 */
class ScreenFilm {
    private var view: View? = null

    /** Põe a película com [cor] (ARGB), ou só troca a cor se ela já está na tela. Falha ao adicionar = fica sem. */
    fun put(svc: AccessibilityService, cor: Int) {
        view?.let { it.setBackgroundColor(cor); return }
        val v = View(svc).apply { setBackgroundColor(cor) }
        val p = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        )
        try { svc.getSystemService(WindowManager::class.java).addView(v, p); view = v } catch (_: Exception) {} // filme é só um enfeite sobre a tela; sem janela, a tela segue normal
    }

    fun remove() {
        val v = view ?: return
        view = null
        try { v.context.getSystemService(WindowManager::class.java).removeView(v) } catch (_: Exception) {}   // limpeza: se já estava fechado/solto, não muda nada
    }
}
