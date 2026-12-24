package br.paulo.tvlauncher.panel

import br.paulo.tvlauncher.settings.Extras
import br.paulo.tvlauncher.settings.TamanhoTexto
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/** "Letra maior" pedido no painel com a letra já no maior tamanho: nada é prometido e o Desfazer anterior continua valendo. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class PanelPhraseLimitTest {
    private val ctx get() = RuntimeEnvironment.getApplication()

    @After fun limpar() { Extras.prefs(ctx).edit().clear().commit(); TamanhoTexto.definir(ctx, 100) }

    private fun pedir(valor: String) =
        PainelConfig.mudar(ctx, JSONObject().put("campo", "pedido").put("valor", valor), true) {}

    private fun semEfeito() = PainelConfig.estado(ctx).getJSONArray("pedidosSemEfeito").toString()

    @Test fun atTheLimitThePhraseIsNotOfferedAndUndoStillGoesBack() {
        TamanhoTexto.definir(ctx, TamanhoTexto.OPCOES[TamanhoTexto.OPCOES.lastIndex - 1])
        assertFalse(semEfeito().contains("text_bigger"))
        pedir("text_bigger")
        assertEquals(TamanhoTexto.OPCOES.last(), TamanhoTexto.atual(ctx))
        assertTrue(semEfeito().contains("text_bigger"))
        pedir("text_bigger")   // página velha ainda oferecendo
        pedir("desfazer")
        assertEquals(TamanhoTexto.OPCOES[TamanhoTexto.OPCOES.lastIndex - 1], TamanhoTexto.atual(ctx))
    }
}
