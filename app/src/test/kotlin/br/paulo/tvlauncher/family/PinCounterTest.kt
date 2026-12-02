package br.paulo.tvlauncher.family

import android.content.Context
import android.content.SharedPreferences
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
        assertEquals(3, PinCounter.checked(ctx, area, parents = false, family = true)!!.erros)
        val depois = PinCounter.read(ctx, area)
        assertEquals(antes.copy(vistoParede = 0, vistoElapsed = 0), depois.copy(vistoParede = 0, vistoElapsed = 0))
        assertEquals(4, PinCounter.checked(ctx, area, parents = false, family = false)!!.erros)
        val ev = SofyBusTv.events(ctx)
        assertEquals(listOf("$area:1", "$area:2", "$area:3", "$area:4"), ev.filter { it.kind == "pin_wrong" }.map { it.detail })
        assertTrue(SofyLessons.pinWentBack(ev).isEmpty())
        // O dos pais zera, com rastro de acerto.
        assertEquals(0, PinCounter.checked(ctx, area, parents = true, family = false)!!.erros)
        assertEquals(listOf(area), SofyBusTv.events(ctx).filter { it.kind == "pin_ok" }.map { it.detail })
    }

    /** O estado de uma versão anterior (só hora da TV) vira o formato novo na primeira leitura, e fica gravado. */
    @Test fun estadoAntigoConvertidoNaPrimeiraLeitura() {
        val agora = System.currentTimeMillis()
        ctx.getSharedPreferences(area, Context.MODE_PRIVATE).edit()
            .putInt("erros", 6).putLong("ate", agora - 1_000L).putLong("ultimo", agora - 3 * 3_600_000L).commit()
        assertEquals(TentativasPin.SEM_ELAPSED, PinCounter.read(ctx, area).elapsedErro)
        // Conservador: como se o erro fosse agora; o "ate" já passado não acaba a espera.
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
            .putInt("erros", 2).putLong("ultimo", System.currentTimeMillis() - 60_000L).putLong("elapsed", -1L).commit()
        assertEquals(TentativasPin.SEM_ELAPSED, PinCounter.read(ctx, area).elapsedErro)
        PinCounter.waitMs(ctx, area)
        assertEquals(2, PinCounter.read(ctx, area).erros)
    }

    /** Revisão de 02/12/2026: o estado antigo com o último erro de semanas atrás é esquecido na conversão, não bloqueia. */
    @Test fun estadoAntigoDeSemanasAtrasEsquecido() {
        val agora = System.currentTimeMillis()
        ctx.getSharedPreferences(area, Context.MODE_PRIVATE).edit()
            .putInt("erros", 11).putLong("ate", agora - 20 * 24 * 3_600_000L).putLong("ultimo", agora - 21 * 24 * 3_600_000L).commit()
        assertEquals(0L, PinCounter.waitMs(ctx, area))
        assertEquals(0, PinCounter.read(ctx, area).erros)
        assertEquals(1, PinCounter.checked(ctx, area, parents = false, family = false)!!.erros)
    }

    /**
     * Revisão de 02/12/2026: a leitura comum grava só "visto"/"visto_elapsed" (não regrava erros e espera, que de outro
     * processo podiam sair de uma cópia velha); o reinício grava o estado inteiro.
     */
    @Test fun leituraComumGravaSoOVisto() {
        val chaves = mutableListOf<String>()
        val gravador = Gravador(ctx, chaves)
        val t = 1_000_000_000L
        var e = TentativasPin.Estado()
        repeat(6) { e = TentativasPin.errou(e, TentativasPin.Agora(t, 500_000L, 3)) }
        PinCounter.write(ctx, area, e)
        val lido = PinCounter.current(gravador, area, TentativasPin.Agora(t + 10_000L, 510_000L, 3))
        assertEquals(setOf("visto", "visto_elapsed"), chaves.toSet())
        assertEquals(6, lido.erros)
        assertEquals(lido, PinCounter.read(ctx, area))
        // Nada mudou: não grava.
        chaves.clear()
        PinCounter.current(gravador, area, TentativasPin.Agora(t + 10_000L, 510_000L, 3))
        assertTrue(chaves.isEmpty())
        // Reiniciou: a espera que recomeça e o tempo desligada vão com o estado inteiro.
        val depois = PinCounter.current(gravador, area, TentativasPin.Agora(t + 3_600_000L, 5_000L, 4))
        assertTrue(chaves.containsAll(listOf("erros", "elapsed", "espera", "boot", "visto", "visto_elapsed")))
        assertEquals(depois, PinCounter.read(ctx, area))
        assertEquals(4, depois.boot)
    }

    /**
     * Revisão de 02/12/2026: voltar para uma versão anterior e errar lá. Ela grava só "erros", "ate" e "ultimo" e deixa
     * "elapsed", "visto_elapsed" e "credito" velhos; "ultimo" deixa de bater com "ultimo_v2" e o estado vale como antigo
     * (conservador: a espera dos erros novos recomeça inteira), em vez de os erros novos herdarem o relógio velho.
     */
    @Test fun voltarDeVersaoEErrarLaValeComoAntigo() {
        repeat(4) { PinCounter.checked(ctx, area, parents = false, family = false) }
        val gravado = PinCounter.read(ctx, area)
        assertTrue(gravado.elapsedErro != TentativasPin.SEM_ELAPSED)
        assertEquals(gravado.ultimoErro, ctx.getSharedPreferences(area, Context.MODE_PRIVATE).getLong("ultimo_v2", -1))
        // A versão anterior errou mais uma vez, sem tocar nas chaves novas.
        val agora = System.currentTimeMillis()
        ctx.getSharedPreferences(area, Context.MODE_PRIVATE).edit()
            .putInt("erros", 5).putLong("ate", agora + 240_000L).putLong("ultimo", agora + 1).commit()
        val lido = PinCounter.read(ctx, area)
        assertEquals(TentativasPin.SEM_ELAPSED, lido.elapsedErro)
        assertEquals(0L, lido.credito)
        // A primeira leitura converte: 5 erros, a espera deles inteira a partir de agora, e grava o formato novo.
        assertEquals(TentativasPin.esperaDe(5), PinCounter.waitMs(ctx, area))
        val convertido = PinCounter.read(ctx, area)
        assertEquals(5, convertido.erros)
        assertTrue(convertido.elapsedErro != TentativasPin.SEM_ELAPSED)
        // Sem "ultimo_v2" (gravado antes desta revisão) também vale como antigo.
        ctx.getSharedPreferences(area, Context.MODE_PRIVATE).edit().remove("ultimo_v2").commit()
        assertEquals(TentativasPin.SEM_ELAPSED, PinCounter.read(ctx, area).elapsedErro)
    }

    /**
     * Revisão de 02/12/2026: uma caixa aberta antes de a espera começar (outra caixa errou o 5º PIN no meio) não confere
     * nada enquanto a espera corre: nem o PIN dos pais libera, nem o errado conta mais um erro ou manda rastro.
     */
    @Test fun duranteAEsperaNenhumPinVale() {
        repeat(TentativasPin.ERROS_LIVRES) { PinCounter.checked(ctx, area, parents = false, family = false) }
        assertTrue(PinCounter.waitMs(ctx, area) > 0L)
        val antes = SofyBusTv.events(ctx).count { it.kind.startsWith("pin_") }
        assertEquals(null, PinCounter.checked(ctx, area, parents = true, family = false))
        assertEquals(null, PinCounter.checked(ctx, area, parents = false, family = true))
        assertEquals(null, PinCounter.checked(ctx, area, parents = false, family = false))
        assertEquals(TentativasPin.ERROS_LIVRES, PinCounter.read(ctx, area).erros)
        assertEquals(antes, SofyBusTv.events(ctx).count { it.kind.startsWith("pin_") })
        // Sem espera (4 erros), o PIN dos pais vale.
        ctx.getSharedPreferences(area, Context.MODE_PRIVATE).edit().clear().commit()
        repeat(TentativasPin.ERROS_LIVRES - 1) { PinCounter.checked(ctx, area, parents = false, family = false) }
        assertEquals(0, PinCounter.checked(ctx, area, parents = true, family = false)!!.erros)
    }

    /** Contexto que anota as chaves postas em cada gravação das preferências. */
    private class Gravador(base: Context, val chaves: MutableList<String>) : android.content.ContextWrapper(base) {
        override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences {
            val real = baseContext.getSharedPreferences(name, mode)
            return object : SharedPreferences by real {
                override fun edit(): SharedPreferences.Editor {
                    val ed = real.edit()
                    return object : SharedPreferences.Editor by ed {
                        override fun putLong(key: String?, value: Long): SharedPreferences.Editor { chaves += key!!; ed.putLong(key, value); return this }
                        override fun putInt(key: String?, value: Int): SharedPreferences.Editor { chaves += key!!; ed.putInt(key, value); return this }
                    }
                }
            }
        }
    }
}
