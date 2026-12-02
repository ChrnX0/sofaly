package br.paulo.tvlauncher

import android.app.Activity
import android.content.DialogInterface
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import br.paulo.tvlauncher.family.PinNaTela
import br.paulo.tvlauncher.panel.PainelArmazem
import br.paulo.tvlauncher.resources.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowToast

/**
 * lending-F1 (02/12/2026), o comportamento e não só o texto do código: no PIN que libera poder emprestado
 * (PinNaTela com soControle), o OK só confirma quando a tecla que o gerou veio de um controle de verdade. Um clique sem
 * tecla nenhuma (acessibilidade, performClick) ou depois de uma tecla injetada pelo shell (`input keyevent`: aparelho
 * VIRTUAL_KEYBOARD sem fonte HDMI) é recusado e o diálogo continua aberto.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class PinSoControleTest {
    private lateinit var tela: Activity
    private var acertou = false

    @Before fun preparar() {
        tela = Robolectric.buildActivity(Activity::class.java).setup().get()
        PainelArmazem.definirPin(tela, "135790")
        acertou = false
    }

    private fun abrir(soControle: Boolean): CaixaTv.Janela {
        PinNaTela.pedir(tela, "teste", soControle = soControle) { acertou = true }
        val d = ShadowDialog.getLatestDialog() as CaixaTv.Janela
        assertTrue(d.isShowing)
        return d
    }

    private fun ok(d: CaixaTv.Janela) = d.getButton(DialogInterface.BUTTON_POSITIVE)!!

    /** Tecla OK com [fonte]: InputDevice.SOURCE_HDMI = controle pelo CEC; SOURCE_KEYBOARD = `input keyevent` do shell. */
    private fun tecla(acao: Int, fonte: Int): KeyEvent {
        val t = SystemClock.uptimeMillis()
        return KeyEvent(t, t, acao, KeyEvent.KEYCODE_DPAD_CENTER, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, fonte)
    }

    @Test fun cliqueSemTeclaNaoConfirma() {
        val d = abrir(soControle = true)
        assertTrue(ok(d).performClick())
        assertTrue("o diálogo devia continuar aberto", d.isShowing)
        assertFalse(acertou)
        assertEquals(tela.getString(R.string.emp_so_controle), ShadowToast.getTextOfLatestToast())
    }

    @Test fun teclaInjetadaNaoConfirma() {
        val d = abrir(soControle = true)
        d.dispatchKeyEvent(tecla(KeyEvent.ACTION_DOWN, InputDevice.SOURCE_KEYBOARD))
        ok(d).performClick()   // o clique na mesma entrega da tecla, antes do post que apaga a marca
        assertTrue("tecla do shell não confirma", d.isShowing)
        assertEquals(tela.getString(R.string.emp_so_controle), ShadowToast.getTextOfLatestToast())
    }

    @Test fun teclaDoControleConfirma() {
        val d = abrir(soControle = true)
        d.dispatchKeyEvent(tecla(KeyEvent.ACTION_DOWN, InputDevice.SOURCE_HDMI))
        ok(d).performClick()
        assertFalse("OK do controle fecha e confere o PIN", d.isShowing)
    }

    /** Contraprova: sem soControle (PIN comum das Configurações), o clique confirma como sempre. */
    @Test fun semSoControleCliqueConfirma() {
        val d = abrir(soControle = false)
        ok(d).performClick()
        assertFalse(d.isShowing)
    }
}
