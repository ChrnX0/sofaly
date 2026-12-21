package br.paulo.tvlauncher

import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowToast

/**
 * Tocar num resultado da busca e a tela não abrir não pode ser silêncio: a pessoa precisa ver o aviso.
 * Roda o caminho real (Toast do Android sob Robolectric); só o `startActivity` é trocado para poder recusar.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class AbrirOuAvisarTest {
    private val ctx get() = RuntimeEnvironment.getApplication()

    @Test
    fun abriuNaoAvisaNada() {
        ShadowToast.reset()
        var recebido: Intent? = null
        val ok = AbrirOuAvisar.tela(ctx, Intent("x.ABRIR")) { recebido = it }
        assertTrue(ok)
        assertEquals("x.ABRIR", recebido?.action)
        assertEquals(0, org.robolectric.shadows.ShadowToast.shownToastCount())
    }

    @Test
    fun recusaDoAndroidViraAvisoNaTela() {
        ShadowToast.reset()
        val ok = AbrirOuAvisar.tela(ctx, Intent("x.ABRIR")) { throw android.content.ActivityNotFoundException("sem tela") }
        assertFalse(ok)
        assertEquals(ctx.getString(br.paulo.tvlauncher.resources.R.string.cruz_nao_abriu), ShadowToast.getTextOfLatestToast())
    }
}
