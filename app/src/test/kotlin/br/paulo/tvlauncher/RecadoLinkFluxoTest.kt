package br.paulo.tvlauncher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import br.paulo.tvlauncher.alarm.NaoPerturbe
import br.paulo.tvlauncher.panel.PainelExtras
import br.paulo.tvlauncher.settings.Extras
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * Recado por link (checklist 252, 575): o fluxo do Home Assistant, POST /recado/<token>, do token ao aviso na tela.
 * A tela do aviso é de mentira (TvNotice.Display) e só anota o que foi pedido; o desenho do aviso e a chamada vinda de
 * um Home Assistant real não foram verificados.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class RecadoLinkFluxoTest {
    private val ctx get() = RuntimeEnvironment.getApplication()

    private class Aviso(val titulo: String, val texto: String, val segundos: Int)
    private val avisos = ArrayList<Aviso>()
    private var resposta = TvNotice.Result.SHOWN
    private var antes: TvNotice.Display? = null

    @Before fun prepara() {
        antes = TvNotice.display
        TvNotice.display = object : TvNotice.Display {
            override fun show(ctx: Context, title: String, text: String, seconds: Int, sound: Boolean, keepIfScreenOff: Boolean,
                              image: Bitmap?, icon: Drawable?, history: Boolean, priority: NaoPerturbe.Tipo, seenId: String?): TvNotice.Result {
                avisos += Aviso(title, text, seconds); return resposta
            }
            override fun quick(ctx: Context, title: String, text: String, seconds: Int) {}
        }
        Extras.definir(ctx, Extras.Chave.RECADO_LINK, false)
        Extras.definirTexto(ctx, "recado_link_resumo", "")
        limiteZerado()
    }

    @After fun limpa() { TvNotice.display = antes; Extras.definir(ctx, Extras.Chave.RECADO_LINK, false) }

    /** O limite de 1 recado a cada 3 s é do processo; cada teste começa sem ele. */
    private fun limiteZerado() {
        val f = PainelExtras::class.java.getDeclaredField("ultimoRecadoLink").apply { isAccessible = true }
        f.setLong(null, 0L)
    }

    private fun post(token: String, corpo: String?) = PainelExtras.recadoPorLink(ctx, "POST", token, corpo, "192.168.0.9")

    @Test fun semLinkCriadoOuChaveDesligadaDa404SemDizerQual() {
        assertEquals(404, post("a".repeat(32), """{"message":"oi"}""").first)
        val t = PainelExtras.novoLinkRecado(ctx)
        assertEquals("chave desligada", 404, post(t, """{"message":"oi"}""").first)
        assertTrue(avisos.isEmpty())
    }

    @Test fun tokenCertoMostraTituloTextoEDuracaoNoFormatoDoTvOverlay() {
        val t = PainelExtras.novoLinkRecado(ctx); Extras.definir(ctx, Extras.Chave.RECADO_LINK, true)
        assertEquals(200, post(t, """{"title":"Campainha","message":"Tem alguém na porta","duration":20}""").first)
        val a = avisos.single()
        assertEquals("Campainha", a.titulo); assertEquals("Tem alguém na porta", a.texto); assertEquals(20, a.segundos)
    }

    @Test fun tokenErradoOuDeLinkAntigoDa404() {
        val velho = PainelExtras.novoLinkRecado(ctx); Extras.definir(ctx, Extras.Chave.RECADO_LINK, true)
        val novo = PainelExtras.novoLinkRecado(ctx)   // trocar o link invalida o anterior
        assertEquals(404, post(velho, """{"message":"oi"}""").first)
        assertEquals(404, post("zzz", """{"message":"oi"}""").first)
        assertEquals(404, post("../cena/" + novo, """{"message":"oi"}""").first)
        assertTrue(avisos.isEmpty())
        assertEquals(200, post(novo, """{"message":"oi"}""").first)
    }

    @Test fun soAceitaPostEcorpoValido() {
        val t = PainelExtras.novoLinkRecado(ctx); Extras.definir(ctx, Extras.Chave.RECADO_LINK, true)
        assertEquals(405, PainelExtras.recadoPorLink(ctx, "GET", t, null, "x").first)
        assertEquals(400, post(t, "não é json").first)
        assertEquals(400, post(t, """{"duration":10}""").first)
        assertTrue(avisos.isEmpty())
    }

    @Test fun maisDeUmRecadoEm3sDa429EDuracaoFicaEntre5e300() {
        val t = PainelExtras.novoLinkRecado(ctx); Extras.definir(ctx, Extras.Chave.RECADO_LINK, true)
        assertEquals(200, post(t, """{"message":"um","duration":1}""").first)
        assertEquals(429, post(t, """{"message":"dois"}""").first)
        assertEquals(5, avisos.single().segundos)
        limiteZerado()
        assertEquals(200, post(t, """{"message":"três","duration":9999}""").first)
        assertEquals(300, avisos.last().segundos)
    }

    @Test fun semAcessibilidadeNaTvDa409() {
        val t = PainelExtras.novoLinkRecado(ctx); Extras.definir(ctx, Extras.Chave.RECADO_LINK, true)
        resposta = TvNotice.Result.NO_ACCESSIBILITY
        val r = post(t, """{"message":"oi"}""")
        assertEquals(409, r.first)
        assertEquals("sem_acessibilidade", r.second.getString("erro"))
    }

    @Test fun formatoEmPortuguesTambemFunciona() {
        val t = PainelExtras.novoLinkRecado(ctx); Extras.definir(ctx, Extras.Chave.RECADO_LINK, true)
        assertEquals(200, post(t, """{"titulo":"Lavanderia","texto":"Acabou","segundos":12}""").first)
        assertEquals("Lavanderia", avisos.single().titulo); assertEquals(12, avisos.single().segundos)
    }
}
