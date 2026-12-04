package br.paulo.tvlauncher

import android.graphics.Color
import br.paulo.tvlauncher.settings.FiltroNoturno
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * Filtro noturno (checklist 244, 556): a cor da película e o "ligar/desligar agora" sem o serviço de acessibilidade
 * (a regra do horário já está em IdeiasPesquisaTest e CatalogoAcoesTest). Não verificado: a película desenhada na TV.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class FiltroNoturnoForcarTest {
    private val ctx get() = RuntimeEnvironment.getApplication()

    @Test fun corEhAmbarEOpacidadeCresceComAForcaAteSetentaPorCento() {
        assertEquals(0, Color.alpha(FiltroNoturno.cor(0)))
        assertEquals((100 * 0.70f * 255 / 100).toInt(), Color.alpha(FiltroNoturno.cor(100)))
        assertTrue(Color.alpha(FiltroNoturno.cor(50)) in 1 until Color.alpha(FiltroNoturno.cor(100)))
        assertEquals("força fora da faixa é presa", FiltroNoturno.cor(100), FiltroNoturno.cor(500))
        assertEquals(FiltroNoturno.cor(0), FiltroNoturno.cor(-9))
        val c = FiltroNoturno.cor(35)
        assertTrue("âmbar: vermelho acima do azul", Color.red(c) > Color.blue(c))
    }

    @Test fun forcarSemServicoDeAcessibilidadeDizOMotivoEGuardaOPedido() {
        val motivo = FiltroNoturno.forcar(ctx, true)
        assertNotNull("sem o serviço não há como pôr a película", motivo)
        val p = ctx.getSharedPreferences("filtro_forcado", android.content.Context.MODE_PRIVATE)
        assertTrue(p.getBoolean("ligado", false))
        val ate = p.getLong("ate", 0L)
        val agora = System.currentTimeMillis()
        assertTrue("vale até a janela virar, no máximo 12 h", ate > agora && ate <= agora + FiltroNoturno.MAX_FORCADO_MIN * 60_000L + 1000)
    }
}
