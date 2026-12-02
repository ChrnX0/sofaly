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
 */
class TeclaDoControle {
    private val antes: Set<Int>? = runCatching { InputDevice.getDeviceIds().toSet() }.getOrNull()

    fun fisica(e: KeyEvent): Boolean =
        CuidarDeLonge.teclaDeGente(e.deviceId, e.source, KeyCharacterMap.VIRTUAL_KEYBOARD, InputDevice.SOURCE_HDMI) &&
            CuidarDeLonge.aparelhoDeAntes(e.deviceId, antes)

    /** OK (centro, Enter) de um controle de verdade. */
    fun okFisico(e: KeyEvent): Boolean = SegurarOk.ehOk(e.keyCode) && fisica(e)
}
