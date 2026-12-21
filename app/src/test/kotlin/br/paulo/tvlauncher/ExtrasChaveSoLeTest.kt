package br.paulo.tvlauncher

import android.content.Context
import android.content.Intent
import br.paulo.tvlauncher.settings.ComandosExtras
import br.paulo.tvlauncher.settings.Extras
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/** EXTRAS "chave" sem --ez ligado só lê: antes gravava false e desligava a chave sem ninguém pedir (10/12/2026). */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34])
class ExtrasChaveSoLeTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    private val chave = Extras.Chave.NAO_PERTURBE_FILME

    @Test fun semLigadoNaoGrava() {
        Extras.definir(ctx, chave, true)
        val r = ComandosExtras.tratar(ctx, Intent().putExtra("o", "chave").putExtra("nome", chave.name))
        assertTrue(r, r.startsWith("${chave.name}=true"))
        assertTrue("a leitura não pode mudar a chave", Extras.ligado(ctx, chave))
    }

    @Test fun comLigadoAindaGrava() {
        Extras.definir(ctx, chave, true)
        val off = ComandosExtras.tratar(ctx, Intent().putExtra("o", "chave").putExtra("nome", chave.name).putExtra("ligado", false))
        assertEquals("${chave.name}=false", off)
        assertTrue(!Extras.ligado(ctx, chave))
    }
}
