package br.paulo.onetv.celular

import android.app.Activity
import android.content.pm.PackageManager

/**
 * Pergunta de permissão que sabe se o Android chegou a mostrar a pergunta, para o painel e o leitor de QR.
 * "Bloqueada" só é verdade quando ele nega SEM perguntar: ter sido negada antes e o sistema não sugerir explicação
 * também acontece com o "só desta vez" vencido, a permissão retirada por falta de uso e a pergunta fechada sem escolher.
 * Sinal (medido no emulador Android 11, e no 14 ao fechar a pergunta): a pergunta na tela tira o foco antes da resposta; a
 * negativa calada responde sem o foco sair. Na dúvida (sem foco ao perguntar) não conclui bloqueio.
 */
class PermissionAsk(private val activity: Activity) {
    private var focused = false
    private var everFocused = false
    private var focusedWhenAsked = false
    private var lostFocus = false
    private var pending: (() -> Unit)? = null

    fun ask(permissions: Array<String>, code: Int) {
        val request = {
            focusedWhenAsked = focused
            lostFocus = false
            activity.requestPermissions(permissions, code)
        }
        // Um diálogo nosso por cima ("Tentar de novo"): pergunta quando a janela voltar, senão não dá para ver se saiu.
        if (everFocused && !focused) pending = request else request()
    }

    /** Ligar no onWindowFocusChanged da tela. */
    fun focusChanged(hasFocus: Boolean) {
        focused = hasFocus
        if (!hasFocus) { lostFocus = true; return }
        everFocused = true
        pending?.let { pending = null; it() }
    }

    /** Só faz sentido dentro do onRequestPermissionsResult da pergunta feita por [ask]. */
    fun blocked(permission: String): Boolean = focusedWhenAsked && !lostFocus &&
        activity.checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED &&
        !activity.shouldShowRequestPermissionRationale(permission)
}
