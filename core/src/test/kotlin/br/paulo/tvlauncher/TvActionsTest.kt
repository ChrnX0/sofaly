package br.paulo.tvlauncher

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** O gancho dos efeitos da IA: o null do app é "feito"; sem ligação o pedido recebe o motivo, nunca o null. */
class TvActionsTest {
    private val nada = object : TvActions.Actions {
        override fun sleepTimer(ctx: Context, minutes: Int): String? = null
        override fun nightFilter(ctx: Context, on: Boolean): String? = null
        override fun homeReady(ctx: Context) = false
        override fun homeAction(ctx: Context, entity: String, action: String) = "ok"
        override fun pluginButton(ctx: Context, pkg: String) = false
        override fun pauseApp(ctx: Context, pkg: String) {}
    }

    @Test fun semLigacaoNuncaDizFeito() {
        assertEquals(TvActions.NOT_CONNECTED, TvActions.reply(null) { null })
        assertEquals(TvActions.NOT_CONNECTED, TvActions.reply(null) { "outro motivo" })
    }

    @Test fun ligadoRepassaOQueOAppDisse() {
        assertNull(TvActions.reply(nada) { null })
        assertEquals("sem filtro", TvActions.reply(nada) { "sem filtro" })
    }
}
