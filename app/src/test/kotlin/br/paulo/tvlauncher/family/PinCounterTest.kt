package br.paulo.tvlauncher.family

import android.content.Context
import br.paulo.tvlauncher.observer.SofyBusTv
import br.paulo.tvlauncher.observer.SofyLessons
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/** O contador do PIN nas preferências (revisão de 02/12/2026): rastro para a Sofy e estado normalizado gravado. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class PinCounterTest {
    private val ctx get() = RuntimeEnvironment.getApplication()
    private val area = "config_pin"

    /** O PIN da família no meio dos erros não grava nem manda rastro: a Sofy não vê o contador "voltar". */
    @Test fun pinDaFamiliaNaoFazASofyAcusar() {
        repeat(3) { PinCounter.checked(ctx, area, parents = false, family = false) }
        val antes = PinCounter.read(ctx, area)
        assertEquals(3, PinCounter.checked(ctx, area, parents = false, family = true).erros)
        val depois = PinCounter.read(ctx, area)
        assertEquals(antes.copy(vistoParede = 0, vistoElapsed = 0), depois.copy(vistoParede = 0, vistoElapsed = 0))
        assertEquals(4, PinCounter.checked(ctx, area, parents = false, family = false).erros)
        val ev = SofyBusTv.events(ctx)
        assertEquals(listOf("$area:1", "$area:2", "$area:3", "$area:4"), ev.filter { it.kind == "pin_wrong" }.map { it.detail })
        assertTrue(SofyLessons.pinWentBack(ev).isEmpty())
        // O dos pais zera, com rastro de acerto.
        assertEquals(0, PinCounter.checked(ctx, area, parents = true, family = false).erros)
        assertEquals(listOf(area), SofyBusTv.events(ctx).filter { it.kind == "pin_ok" }.map { it.detail })
    }

    /** O estado de uma versão anterior (só hora da TV) vira o formato novo na primeira leitura, e fica gravado. */
    @Test fun estadoAntigoConvertidoNaPrimeiraLeitura() {
        val agora = System.currentTimeMillis()
        ctx.getSharedPreferences(area, Context.MODE_PRIVATE).edit()
            .putInt("erros", 6).putLong("ate", agora - 1_000L).putLong("ultimo", agora - 3 * 24 * 3_600_000L).commit()
        assertEquals(TentativasPin.SEM_ELAPSED, PinCounter.read(ctx, area).elapsedErro)
        // Conservador: como se o erro fosse agora; a data velha não esquece nem acaba a espera.
        assertTrue(PinCounter.waitMs(ctx, area) > 0L)
        val gravado = PinCounter.read(ctx, area)
        assertEquals(6, gravado.erros)
        assertTrue(gravado.elapsedErro != TentativasPin.SEM_ELAPSED)
        assertEquals(TentativasPin.esperaDe(6), gravado.esperaMs)
        // Normalizar não manda rastro (não é erro nem acerto).
        assertTrue(SofyBusTv.events(ctx).none { it.kind.startsWith("pin_") })
    }

    /** "elapsed" negativo sem "visto_elapsed": a revisão anterior regravava o estado antigo assim. Vale como antigo. */
    @Test fun elapsedNegativoDaRevisaoAnteriorValeComoAntigo() {
        ctx.getSharedPreferences(area, Context.MODE_PRIVATE).edit()
            .putInt("erros", 2).putLong("ultimo", 1L).putLong("elapsed", -1L).commit()
        assertEquals(TentativasPin.SEM_ELAPSED, PinCounter.read(ctx, area).elapsedErro)
        PinCounter.waitMs(ctx, area)
        assertEquals(2, PinCounter.read(ctx, area).erros)
    }
}
