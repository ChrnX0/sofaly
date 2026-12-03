package br.paulo.tvlauncher

import android.content.Context
import br.paulo.tvlauncher.weather.Eclipse
import br.paulo.tvlauncher.weather.TomorrowLine
import br.paulo.tvlauncher.weather.WeatherConfig
import java.util.Calendar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * Checklist do clima (03/12/2026), a parte que roda sem a TV:
 *  - a linha "amanhã" da ilha, de ponta a ponta: o que a HOME gravou (prefs "clima") vira o texto, só à noite, só com dado novo;
 *  - o eclipse (Eclipse.kt, sem teste até aqui): fora da janela não existe, no máximo cobre o que a tabela diz, e os contatos são 0.
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "en")
class ClimaChecklistTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    private fun prefs() = ctx.getSharedPreferences(Prefs.CLIMA, Context.MODE_PRIVATE)

    /** Hoje às [hora]:30, no fuso do teste. */
    private fun as_(hora: Int): Long = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, hora); set(Calendar.MINUTE, 30) }.timeInMillis

    private fun gravarAmanha(em: Long, max: Int = 24, min: Int = 16, codigo: Int = 61, chuva: Int = 70) {
        prefs().edit().clear().putLong("em", em).putInt("amanha_max", max).putInt("amanha_min", min)
            .putInt("amanha_codigo", codigo).putInt("amanha_chuva", chuva).commit()
    }

    @Test fun ilhaMostraAmanhaDepoisDas18ComODadoGravado() {
        val agora = as_(20)
        gravarAmanha(agora - 60_000)
        val linha = TomorrowLine.ler(ctx, agora)
        assertNotNull("sem linha às 20h com dado novo", linha)
        assertTrue(linha!!, linha.startsWith("Tomorrow · "))
        assertTrue(linha, linha.contains("24° / 16°"))
        assertTrue("chuva provável traz a chance", linha.contains("70%"))
    }

    @Test fun ilhaNaoFalaDeAmanhaDeDiaNemComDadoVelhoNemSemDado() {
        val noite = as_(20)
        gravarAmanha(noite - 60_000)
        assertNull("de manhã não", TomorrowLine.ler(ctx, as_(10)))
        gravarAmanha(noite - TomorrowLine.VALIDADE_MS - 60_000)
        assertNull("dado de mais de 6 h não vale", TomorrowLine.ler(ctx, noite))
        prefs().edit().clear().commit()
        assertNull("TV que nunca buscou", TomorrowLine.ler(ctx, noite))
    }

    @Test fun chuvaFracaNaoPoeAChanceNaLinha() {
        val agora = as_(21)
        gravarAmanha(agora - 1000, chuva = 5)
        val linha = TomorrowLine.ler(ctx, agora)!!
        assertTrue(linha, !linha.contains("%"))
    }

    // ---- eclipse ----
    private val e = WeatherConfig.eclipsesDe("2026-08-12T17:30:00Z, 2026-08-12T18:30:00Z, 2026-08-12T19:30:00Z, 0.778")
    private val ini = e[0].inicioMs
    private val max = e[0].maximoMs
    private val fim = e[0].fimMs

    @Test fun itemMalformadoDaTabelaDeEclipsesEIgnorado() {
        assertEquals(1, WeatherConfig.eclipsesDe("lixo; 1,2,3; 2026-08-12T17:30:00Z, 2026-08-12T18:30:00Z, 2026-08-12T19:30:00Z, 0.5").size)
        assertEquals(0, WeatherConfig.eclipsesDe("").size)
    }

    @Test fun foraDaJanelaNaoHaEclipse() {
        assertNull(Eclipse.estado(ini - 1, e))
        assertNull(Eclipse.estado(fim + 1, e))
        assertNull("tabela vazia: o ícone nunca muda", Eclipse.estado(max, emptyList()))
    }

    @Test fun noMaximoCobreAMagnitudeDaTabelaENosContatosZero() {
        val m = Eclipse.estado(max, e)!!
        assertEquals("sol fica 0,778 do diâmetro coberto, ~ área entre 0,70 e 0,80", 0.75, m.coberto, 0.05)
        assertEquals("no máximo a lua está no meio", 0f, m.luaX, 0.001f)
        assertEquals(0.0, Eclipse.estado(ini, e)!!.coberto, 0.01)
        assertEquals(0.0, Eclipse.estado(fim, e)!!.coberto, 0.01)
    }

    @Test fun acoberturaSobeAteOMaximoEDesceDepois() {
        val a = Eclipse.estado(ini + (max - ini) / 2, e)!!.coberto
        val b = Eclipse.estado(max, e)!!.coberto
        val c = Eclipse.estado(max + (fim - max) / 2, e)!!.coberto
        assertTrue("antes do máximo cobre menos ($a < $b)", a < b)
        assertTrue("depois do máximo cobre menos ($c < $b)", c < b)
        assertTrue("lua vem da esquerda e sai pela direita", Eclipse.estado(ini + 1000, e)!!.luaX < 0 && Eclipse.estado(fim - 1000, e)!!.luaX > 0)
    }
}
