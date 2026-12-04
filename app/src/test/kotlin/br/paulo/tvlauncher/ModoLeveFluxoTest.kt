package br.paulo.tvlauncher

import android.provider.Settings
import br.paulo.tvlauncher.alarm.ModoLeve
import br.paulo.tvlauncher.observer.ModoLeveTv
import br.paulo.tvlauncher.settings.Extras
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
 * Modo leve (checklist 250, 560): ligar põe as 3 escalas de animação em 0,5x guardando o "antes"; desfazer devolve o
 * que o dono tinha; ligar duas vezes não perde o original; desfazer sem nada guardado não mexe nas animações.
 * Settings.Global é o do Robolectric. Não verificado: a TV de verdade com a WRITE_SECURE_SETTINGS concedida.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class ModoLeveFluxoTest {
    private val ctx get() = RuntimeEnvironment.getApplication()
    private val cr get() = ctx.contentResolver
    private fun escala(k: String) = Settings.Global.getFloat(cr, k)

    @Before fun prepara() {
        ModoLeve.CHAVES.forEachIndexed { i, k -> Settings.Global.putFloat(cr, k, if (i == 1) 1.5f else 1f) }
        Extras.definirTexto(ctx, ModoLeve.CHAVE_ANTES, "")
        Extras.definir(ctx, Extras.Chave.MODO_LEVE, false)
    }

    @Test fun ligarPoeMeioXEDesfazerDevolveOQueTinha() {
        assertTrue(ModoLeveTv.ligar(ctx))
        ModoLeve.CHAVES.forEach { assertEquals(it, 0.5f, escala(it), 0f) }
        assertTrue(ModoLeveTv.desfazer(ctx))
        assertEquals(1f, escala(ModoLeve.CHAVES[0]), 0f)
        assertEquals("o dono tinha 1,5x nesta", 1.5f, escala(ModoLeve.CHAVES[1]), 0f)
        assertEquals(1f, escala(ModoLeve.CHAVES[2]), 0f)
        assertEquals("o guardado é limpo", "", Extras.texto(ctx, ModoLeve.CHAVE_ANTES))
    }

    @Test fun ligarDuasVezesNaoGravaMeioComoOriginal() {
        ModoLeveTv.ligar(ctx); ModoLeveTv.ligar(ctx)
        ModoLeveTv.desfazer(ctx)
        assertEquals(1.5f, escala(ModoLeve.CHAVES[1]), 0f)
    }

    @Test fun desfazerSemNadaGuardadoNaoMexeNasAnimacoes() {
        Settings.Global.putFloat(cr, ModoLeve.CHAVES[0], 0.75f)
        assertTrue(ModoLeveTv.desfazer(ctx)); assertTrue(ModoLeveTv.desfazer(ctx))
        assertEquals(0.75f, escala(ModoLeve.CHAVES[0]), 0f)
    }

    @Test fun escalaNaoDefinidaNoAparelhoVoltaAoPadraoDoAndroid() {
        Settings.Global.putString(cr, ModoLeve.CHAVES[2], null)
        ModoLeveTv.ligar(ctx); ModoLeveTv.desfazer(ctx)
        assertEquals(1f, escala(ModoLeve.CHAVES[2]), 0f)
    }

    @Test fun aplicarSegueAChave() {
        Extras.definir(ctx, Extras.Chave.MODO_LEVE, true)
        assertTrue(ModoLeveTv.aplicar(ctx)); assertEquals(0.5f, escala(ModoLeve.CHAVES[0]), 0f)
        Extras.definir(ctx, Extras.Chave.MODO_LEVE, false)
        assertTrue(ModoLeveTv.aplicar(ctx)); assertEquals(1f, escala(ModoLeve.CHAVES[0]), 0f)
    }
}
