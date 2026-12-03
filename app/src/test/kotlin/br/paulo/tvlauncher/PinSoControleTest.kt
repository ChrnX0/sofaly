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
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.android.controller.ActivityController
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowToast

/**
 * lending-F1 (02/12/2026), o comportamento e não só o texto do código: no PIN que libera poder emprestado
 * (PinNaTela com soControle), o OK só confirma quando a tecla que o gerou veio de um controle de verdade. Um clique sem
 * tecla nenhuma (acessibilidade, performClick) ou depois de uma tecla injetada pelo shell (`input keyevent`: aparelho
 * VIRTUAL_KEYBOARD sem fonte HDMI) é recusado e o diálogo continua aberto.
 *
 * Main vermelha 03/12/2026 (NPE em ShadowToast.show no setup do teste SEGUINTE): o OK que confere roda o PBKDF2 em fundo
 * e volta à tela por runOnUiThread. O teste acabava antes, e esse post ficava no looper principal até o próximo teste
 * do mesmo sandbox, cujo setup o rodava com a Activity e o Toast do teste velho. Agora quem confere espera a resposta
 * dentro do próprio teste ([esperarAviso]) e o @After destrói a Activity (um post atrasado para no isDestroyed).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class PinSoControleTest {
    private lateinit var tela: Activity
    private lateinit var controle: ActivityController<Activity>
    private var acertou = false

    @Before fun preparar() {
        controle = Robolectric.buildActivity(Activity::class.java).setup()
        tela = controle.get()
        PainelArmazem.definirPin(tela, "135790")
        acertou = false
    }

    private fun abrir(soControle: Boolean): CaixaTv.Janela {
        PinNaTela.pedir(tela, "teste", soControle = soControle) { acertou = true }
        val d = ShadowDialog.getLatestDialog() as CaixaTv.Janela
        assertTrue(d.isShowing)
        return d
    }

    @After fun fechar() {
        controle.pause().stop().destroy()
        ShadowLooper.idleMainLooper()
    }

    /** Espera a conferência em fundo voltar à tela (até 20 s: o PBKDF2 é lento no CI) e devolve o último aviso. */
    private fun esperarAviso(esperado: String): String? {
        val ate = System.currentTimeMillis() + 20_000
        while (System.currentTimeMillis() < ate) {
            ShadowLooper.idleMainLooper()
            if (ShadowToast.getTextOfLatestToast() == esperado) return esperado
            Thread.sleep(20)
        }
        return ShadowToast.getTextOfLatestToast()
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
        // Campo vazio = PIN errado: a conferência termina aqui dentro, não no teste seguinte.
        assertEquals(tela.getString(R.string.player_pin_errado), esperarAviso(tela.getString(R.string.player_pin_errado)))
        assertFalse(acertou)
    }

    /** Contraprova: sem soControle (PIN comum das Configurações), o clique confirma como sempre. */
    @Test fun semSoControleCliqueConfirma() {
        val d = abrir(soControle = false)
        ok(d).performClick()
        assertFalse(d.isShowing)
        assertEquals(tela.getString(R.string.player_pin_errado), esperarAviso(tela.getString(R.string.player_pin_errado)))
    }
}
