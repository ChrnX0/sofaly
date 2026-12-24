package br.paulo.tvlauncher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import br.paulo.tvlauncher.alarm.NaoPerturbe
import br.paulo.tvlauncher.privilege.JanelaNaFrente
import br.paulo.tvlauncher.telas.RedeDeTeste
import br.paulo.tvlauncher.weather.AvisoChuva
import br.paulo.tvlauncher.weather.AvisoOficial
import br.paulo.tvlauncher.weather.AvisoTemperatura
import br.paulo.tvlauncher.weather.LocalClima
import java.time.LocalDate
import java.util.Locale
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
 * Os avisos do tempo no caminho real (depuração de 24/12/2026): o alerta oficial de tempestade ia como aviso comum, e o Não
 * perturbe o segurava no meio do filme, contra a regra "alerta oficial passa sempre"; e o aviso que não aparece na tela
 * voltava a cada 30 min como linha nova na central. A tela é de mentira (TvNotice.Display); a rede também.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class WeatherNoticesFlowTest {
    private val ctx get() = RuntimeEnvironment.getApplication()

    private class Aviso(val texto: String, val historico: Boolean, val tipo: NaoPerturbe.Tipo)
    private val avisos = ArrayList<Aviso>()
    private var resposta = TvNotice.Result.SHOWN
    private var antes: TvNotice.Display? = null
    private val linguaAntes = Locale.getDefault()

    @Before fun prepara() {
        antes = TvNotice.display
        TvNotice.display = object : TvNotice.Display {
            override fun show(ctx: Context, title: String, text: String, seconds: Int, sound: Boolean, keepIfScreenOff: Boolean,
                              image: Bitmap?, icon: Drawable?, history: Boolean, priority: NaoPerturbe.Tipo, seenId: String?): TvNotice.Result {
                avisos += Aviso(text, history, priority); return resposta
            }
            override fun quick(ctx: Context, title: String, text: String, seconds: Int) {}
        }
        listOf("aviso_oficial", "aviso_temperatura").forEach { ctx.getSharedPreferences(it, Context.MODE_PRIVATE).edit().clear().commit() }
    }

    @After fun limpa() {
        TvNotice.display = antes
        RedeDeTeste.desligar()
        LocalClima.limpar(ctx)
        JanelaNaFrente.apareceu("com.exemplo.outro")
        Locale.setDefault(linguaAntes)
    }

    private fun inmet(): String {
        val poly = "{\\\"type\\\":\\\"Polygon\\\",\\\"coordinates\\\":[[[-47,-24],[-46,-24],[-46,-23],[-47,-23],[-47,-24]]]}"
        val ontem = LocalDate.now().minusDays(1); val amanha = LocalDate.now().plusDays(2)
        return """{"hoje":[{"id_aviso":7,"id_sequencia":1,"descricao":"Tempestade","severidade":"Perigo","data_inicio":"${ontem}T00:00:00.000Z","hora_inicio":"00:00","data_fim":"${amanha}T00:00:00.000Z","hora_fim":"23:59","poligono":"$poly","riscos":["r"],"instrucoes":["i"],"encerrado":false}],"futuro":[]}"""
    }

    @Test fun alertaOficialPassaPeloNaoPerturbeENaoRepeteNaCentral() {
        LocalClima.gravar(ctx, LocalClima.Lugar("Lugar de teste", -23.55, -46.63, "", ""))
        RedeDeTeste.ligar { url -> if (url.contains("inmet.gov.br")) inmet() else null }
        resposta = TvNotice.Result.DROPPED   // um jogo na frente: só entra na central
        val primeira = AvisoOficial.verificar(ctx)
        assertTrue(primeira, primeira.startsWith("avisou"))
        AvisoOficial.verificar(ctx)          // 30 min depois, ainda no jogo
        assertEquals(listOf(true, false), avisos.map { it.historico })
        assertEquals(listOf(NaoPerturbe.Tipo.ALERTA_OFICIAL, NaoPerturbe.Tipo.ALERTA_OFICIAL), avisos.map { it.tipo })
        resposta = TvNotice.Result.SHOWN     // acabou o jogo: aparece uma vez e não volta
        AvisoOficial.verificar(ctx)
        val depois = AvisoOficial.verificar(ctx)
        assertTrue(depois, depois.startsWith("sem aviso novo"))
        assertEquals(3, avisos.size)
    }

    /** O repetido vai sem histórico, e aviso sem histórico passa pelo Não perturbe: no filme ele nem pode ser tentado. */
    @Test fun avisoComumRepetidoEsperaOFilmeAcabar() {
        JanelaNaFrente.apareceu("com.netflix.ninja")
        assertEquals(TvNotice.Result.DROPPED, AvisoTemperatura.mostrar(ctx, AvisoTemperatura.Tipo.CALOR, 36, repetido = true))
        assertEquals(0, avisos.size)
        JanelaNaFrente.apareceu("com.exemplo.outro")
        assertEquals(TvNotice.Result.SHOWN, AvisoTemperatura.mostrar(ctx, AvisoTemperatura.Tipo.CALOR, 36, repetido = true))
        assertEquals(listOf(false), avisos.map { it.historico })
    }

    /** "15h" é português: em inglês saía "70% chance around 15h". A hora segue o 12/24 h da TV. */
    @Test fun horaDaChuvaNoFormatoDaTv() {
        AvisoChuva.simular(ctx)
        assertTrue(avisos[0].texto, avisos[0].texto.contains(TimeText.hourMinute(15, 0)))
        assertTrue(avisos[0].texto, avisos[0].texto.contains("70"))
    }
}
