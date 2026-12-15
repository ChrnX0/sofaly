package br.paulo.onetv.celular

import android.provider.Settings
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * Alto contraste (caça 14/12/2026): `altoContraste = altoContraste || sistema` nunca voltava a falso; quem desligava o
 * "Texto em alto contraste" com o app aberto seguia vendo bordas e letras de alto contraste até o processo morrer.
 *
 * O teste exercita o comportamento: liga a opção do sistema, chama `atualizar`, desliga, chama de novo. Se o `||`
 * voltar, a segunda leitura continua verdadeira e o teste falha (não depende de como o código está escrito).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class VisualContrasteTest {
    private val ctx get() = RuntimeEnvironment.getApplication()

    private fun sistema(ligado: Boolean) {
        Settings.Secure.putInt(ctx.contentResolver, "high_text_contrast_enabled", if (ligado) 1 else 0)
    }

    @Test fun contrasteSegueOSistemaNosDoisSentidos() {
        sistema(true); Visual.atualizar(ctx)
        assertTrue("sistema ligado: alto contraste ligado", Visual.altoContraste)
        sistema(false); Visual.atualizar(ctx)
        assertFalse("sistema desligado com o app aberto: tem de desligar também", Visual.altoContraste)
        sistema(true); Visual.atualizar(ctx)
        assertTrue("ligar de novo volta a valer", Visual.altoContraste)
    }

    @Test fun semAjusteDoSistemaFicaDesligado() {
        Visual.altoContraste = true
        Settings.Secure.putString(ctx.contentResolver, "high_text_contrast_enabled", null)
        Visual.atualizar(ctx)
        assertFalse("sem o ajuste, não pode herdar um contraste antigo", Visual.altoContraste)
    }
}
