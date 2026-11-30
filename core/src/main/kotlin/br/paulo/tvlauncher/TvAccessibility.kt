package br.paulo.tvlauncher

import android.accessibilityservice.AccessibilityService

/**
 * O serviço de acessibilidade do launcher (AutorizaShizukuService, no :app) visto de fora do app (refatoração G,
 * 30/11/2026). O LauncherApp liga o [source] na partida (CoreHooks). [service] é null quando o serviço não está ligado,
 * igual a `AutorizaShizukuService.instancia`.
 */
object TvAccessibility {
    @Volatile var source: (() -> AccessibilityService?)? = null

    val service: AccessibilityService? get() = source?.invoke()

    val on: Boolean get() = service != null
}
