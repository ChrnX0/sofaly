package br.paulo.tvlauncher

import android.content.ComponentName
import android.content.Intent
import br.paulo.tvlauncher.home.AppChannels
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * Cartão de canal de outro app (caça 02/12/2026): o intent que ele gravou não abre tela nossa nem de terceiro, não
 * leva seletor nem acesso a URI, e um seletor sem pacote não derruba mais a HOME.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class CartaoDeCanalPresoTest {
    private fun uri(s: String) = Intent.parseUri(s, Intent.URI_INTENT_SCHEME)

    @Test fun telaNossaNaoAbre() {
        val i = uri("intent:#Intent;component=tv.sofaly.launcher/br.paulo.tvlauncher.CuidarTelaActivity;S.modo=consentimento;end")
        assertNull(AppChannels.preso(i, "com.exemplo.app"))
    }

    @Test fun outroPacoteNaoAbre() {
        assertNull(AppChannels.preso(uri("intent:#Intent;package=com.terceiro;end"), "com.exemplo.app"))
    }

    @Test fun componenteDoProprioAppVale() {
        val i = AppChannels.preso(Intent().setComponent(ComponentName("com.exemplo.app", "com.exemplo.app.Player")), "com.exemplo.app")
        assertEquals("com.exemplo.app", i?.component?.packageName)
    }

    @Test fun semPacotePrendeAoDoCartao() {
        val i = AppChannels.preso(uri("intent://video/42#Intent;scheme=exemplo;action=android.intent.action.VIEW;end"), "com.exemplo.app")
        assertEquals("com.exemplo.app", i?.`package`)
    }

    @Test fun seletorSaiSemDerrubar() {
        val i = uri("intent:#Intent;action=android.intent.action.VIEW;SEL;component=tv.sofaly.launcher/br.paulo.tvlauncher.VodActivity;end")
        val p = AppChannels.preso(i, "com.exemplo.app")
        assertNull(p?.selector)
        assertEquals("com.exemplo.app", p?.`package`)
    }

    @Test fun semAcessoAUri() {
        val i = Intent(Intent.ACTION_VIEW).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        assertEquals(0, AppChannels.preso(i, "com.exemplo.app")!!.flags and
            (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION))
    }
}
