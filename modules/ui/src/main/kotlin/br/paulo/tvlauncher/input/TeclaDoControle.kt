package br.paulo.tvlauncher.input

import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import br.paulo.tvlauncher.family.CuidarDeLonge

/**
 * "Esta tecla veio de um controle de verdade?" para telas que só aceitam a pessoa na frente da TV (02/12/2026,
 * lending-F1: aprovar poder emprestado e trocar o PIN pelo adb). Mesma regra do consentimento do Cuidar de longe e do
 * pareamento: CuidarDeLonge.teclaDeGente (o `input keyevent` do shell vem do VIRTUAL_KEYBOARD sem fonte HDMI) e
 * CuidarDeLonge.aparelhoDeAntes (teclado falso criado pelo shell DEPOIS de a tela abrir não passa).
 * Crie ao ABRIR a tela: os aparelhos de entrada são lidos uma vez, aqui.
 * Resíduo (o mesmo de lá): um aparelho falso criado ANTES de a tela abrir passa.
 * Resíduo maior (revisão 02/12/2026): um cliente com o shell emprestado (uid 2000, INJECT_EVENTS) pode chamar o
 * IInputManager.injectInputEvent direto com um KeyEvent montado à mão, com deviceId VIRTUAL_KEYBOARD e fonte
 * SOURCE_HDMI, e ele passa por aqui como o OK do CEC. Então esta checagem é defesa em profundidade, não a barreira: a
 * barreira de verdade é recusar a troca do PIN (e o que passa por cima dele) enquanto o empréstimo do shell pode rodar
 * (RegrasEmprestimo.adbSoDoDono / pinPeloAdb / extraSoDoDono), para que o cliente nunca saiba o PIN a digitar.
 */
class TeclaDoControle {
    private val antes: Set<Int>? = runCatching { InputDevice.getDeviceIds().toSet() }.getOrNull()

    fun fisica(e: KeyEvent): Boolean =
        CuidarDeLonge.teclaDeGente(e.deviceId, e.source, KeyCharacterMap.VIRTUAL_KEYBOARD, InputDevice.SOURCE_HDMI) &&
            CuidarDeLonge.aparelhoDeAntes(e.deviceId, antes)

    /** OK (centro, Enter) de um controle de verdade. */
    fun okFisico(e: KeyEvent): Boolean = SegurarOk.ehOk(e.keyCode) && fisica(e)
}
