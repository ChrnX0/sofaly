package br.paulo.tvlauncher

import android.app.Activity
import android.os.Bundle
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import br.paulo.tvlauncher.input.FocusMemory
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * A memória de foco guarda o texto da view em foco e o dos campos digitados, mas senha nunca vai para o estado salvo
 * (o Bundle passa pelo sistema). Antes, o campo de senha em FOCO tinha o texto guardado (09/12/2026).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "pt")
@ConscryptMode(ConscryptMode.Mode.OFF)
class FocusMemoryPasswordTest {
    private fun salvar(tipo: Int): Bundle {
        val a = Robolectric.buildActivity(Activity::class.java).create().get()
        val campo = EditText(a).apply { inputType = tipo; setText("segredo123"); isFocusableInTouchMode = true }
        a.setContentView(LinearLayout(a).apply { addView(campo) })
        campo.requestFocus()
        return Bundle().also { FocusMemory.save(a, it) }
    }

    private fun tudo(b: Bundle): String = b.keySet().joinToString { k -> k + "=" + (b.get(k)?.let { v -> if (v is Bundle) tudo(v) else v.toString() }) }

    @Test fun senhaEmFocoNaoVaiParaOEstadoSalvo() {
        for (tipo in listOf(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD))
            assertFalse("senha no estado salvo: tipo $tipo", tudo(salvar(tipo)).contains("segredo123"))
    }

    @Test fun textoComumContinuaSendoGuardado() {
        assertTrue(tudo(salvar(InputType.TYPE_CLASS_TEXT)).contains("segredo123"))
    }
}
