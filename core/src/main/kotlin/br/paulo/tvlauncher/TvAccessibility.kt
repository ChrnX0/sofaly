package br.paulo.tvlauncher

import android.accessibilityservice.AccessibilityService
import android.view.KeyEvent
import android.view.accessibility.AccessibilityWindowInfo

/**
 * O serviço de acessibilidade do launcher (AutorizaShizukuService, no :app) visto de fora do app (refatoração G,
 * 30/11/2026). O LauncherApp liga o [source] na partida (CoreHooks). [service] é null quando o serviço não está ligado,
 * igual a `AutorizaShizukuService.instancia`.
 */
object TvAccessibility {
    @Volatile var source: (() -> AccessibilityService?)? = null

    /**
     * O funil das teclas do serviço (AutorizaShizukuService.tecla), para a tecla falsa do adb (EXTRAS "tecla", no
     * :privilege) entrar pelo mesmo caminho das teclas de verdade. Recebe o [service] que quem chama já pegou.
     * Ligado no CoreHooks; sem ligar, null.
     */
    @Volatile var keyFunnel: ((AccessibilityService, KeyEvent) -> Boolean)? = null

    val service: AccessibilityService? get() = source?.invoke()

    val on: Boolean get() = service != null

    /**
     * O teclado da TV está na tela agora? Lido na hora, pelas janelas que o serviço já enxerga
     * (flagRetrieveInteractiveWindows): não precisa de evento a mais nem de inscrição. Sem o serviço, false. Era o
     * TecladoCelular.tecladoNaTela (refatoração G, 02/12/2026).
     */
    val keyboardOnScreen: Boolean get() = runCatching {
        service?.windows?.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD } == true
    }.getOrDefault(false)
}
