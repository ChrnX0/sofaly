package br.paulo.tvlauncher.settings

import br.paulo.tvlauncher.family.PerfilDados
import br.paulo.tvlauncher.home.HomeLooks
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * Foco por perfil com os visuais e os objetivos (caça 02/12/2026): o visual e o "Ler melhor" valem no perfil que tem o seu
 * foco, e o desfazer devolve exatamente a escolha do perfil (apaga só se ela não existia).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class ProfileFocusUndoTest {
    private val ctx get() = RuntimeEnvironment.getApplication()
    private val chave = FocusStyle.chaveDoPerfil("ana")

    @Before fun perfilAna() {
        java.io.File(ctx.filesDir, PerfilDados.ARQUIVO_ATIVO).writeText("ana")
        Extras.definirNumero(ctx, FocusStyle.KEY, FocusStyle.RING.ordinal)
        Extras.definirNumero(ctx, chave, FocusStyle.LINE.ordinal)
    }

    @After fun limpar() {
        java.io.File(ctx.filesDir, PerfilDados.ARQUIVO_ATIVO).delete()
        Extras.prefs(ctx).edit().clear().commit()
    }

    @Test fun comoEstavaDevolveOFocoDoPerfil() {
        val foto = HomeLooks.foto(ctx)
        HomeLooks.aplicar(ctx, HomeLooks.Look.EASY)
        assertEquals(FocusStyle.BOX, FocusStyle.ler(ctx))
        HomeLooks.voltar(ctx, foto)
        assertEquals(FocusStyle.LINE.ordinal, Extras.numero(ctx, chave, -1))
        assertEquals(FocusStyle.LINE, FocusStyle.ler(ctx))
    }

    @Test fun comoEstavaApagaOFocoQueOPerfilNaoTinha() {
        Extras.apagar(ctx, chave)
        val foto = HomeLooks.foto(ctx)
        HomeLooks.aplicar(ctx, HomeLooks.Look.EASY)
        HomeLooks.voltar(ctx, foto)
        assertFalse(Extras.prefs(ctx).contains(chave))
        assertEquals(FocusStyle.RING, FocusStyle.ler(ctx))
    }

    @Test fun lerMelhorPoeQuadroNoPerfilEDesfazDevolve() {
        SettingsGoals.aplicar(ctx, SettingsGoals.Goal.READ)
        assertEquals(FocusStyle.BOX, FocusStyle.ler(ctx))
        SettingsGoals.desfazer(ctx)
        assertEquals(FocusStyle.LINE.ordinal, Extras.numero(ctx, chave, -1))
        assertEquals(FocusStyle.RING.ordinal, Extras.numero(ctx, FocusStyle.KEY, -1))
        assertEquals(FocusStyle.LINE, FocusStyle.ler(ctx))
    }

    @Test fun lerMelhorNoPerfilQueHerdavaDesfazSemCriarChave() {
        Extras.apagar(ctx, chave)
        SettingsGoals.aplicar(ctx, SettingsGoals.Goal.READ)
        assertEquals(FocusStyle.BOX, FocusStyle.ler(ctx))
        SettingsGoals.desfazer(ctx)
        assertFalse(Extras.prefs(ctx).contains(chave))
        assertEquals(FocusStyle.RING, FocusStyle.ler(ctx))
    }

    @Test fun visualAtualSegueOFocoDoPerfil() {
        HomeLooks.aplicar(ctx, HomeLooks.Look.MINIMAL)
        Extras.definirNumero(ctx, FocusStyle.KEY, FocusStyle.BOX.ordinal)   // todos com quadro
        Extras.definirNumero(ctx, chave, FocusStyle.LINE.ordinal)   // a Ana com o Fio do Mínimo
        assertEquals(HomeLooks.Look.MINIMAL, HomeLooks.atual(ctx))
        java.io.File(ctx.filesDir, PerfilDados.ARQUIVO_ATIVO).writeText("")
        assertEquals(null, HomeLooks.atual(ctx))
    }

    /** Foto tirada no perfil da Ana, troca para a Bia, outro visual: o "Como estava" devolve o foco da Bia também. */
    @Test fun comoEstavaDevolveOFocoDoPerfilTrocadoNoMeio() {
        val bia = FocusStyle.chaveDoPerfil("bia")
        Extras.definirNumero(ctx, bia, FocusStyle.VEIL.ordinal)
        var foto = HomeLooks.fotoAntesDe(ctx, null)
        HomeLooks.aplicar(ctx, HomeLooks.Look.EASY)
        java.io.File(ctx.filesDir, PerfilDados.ARQUIVO_ATIVO).writeText("bia")
        foto = HomeLooks.fotoAntesDe(ctx, foto)
        HomeLooks.aplicar(ctx, HomeLooks.Look.MINIMAL)
        assertFalse(Extras.prefs(ctx).contains(bia))
        HomeLooks.voltar(ctx, foto)
        assertEquals(FocusStyle.VEIL.ordinal, Extras.numero(ctx, bia, -1))
        assertEquals(FocusStyle.LINE.ordinal, Extras.numero(ctx, chave, -1))
        assertEquals(FocusStyle.RING.ordinal, Extras.numero(ctx, FocusStyle.KEY, -1))
        assertEquals(FocusStyle.VEIL, FocusStyle.ler(ctx))
    }

    /** O mesmo pelo painel web (PainelConfig guarda a foto entre pedidos). */
    @Test fun painelVoltaOFocoDoPerfilTrocadoNoMeio() {
        val bia = FocusStyle.chaveDoPerfil("bia")
        Extras.definirNumero(ctx, bia, FocusStyle.VEIL.ordinal)
        fun mudar(v: String) = br.paulo.tvlauncher.panel.PainelConfig.mudar(ctx,
            org.json.JSONObject().put("campo", "visualPronto").put("valor", v), false) {}
        mudar("easy")
        java.io.File(ctx.filesDir, PerfilDados.ARQUIVO_ATIVO).writeText("bia")
        mudar("minimal")
        assertEquals("minimal", br.paulo.tvlauncher.panel.PainelConfig.estado(ctx).optString("visualPronto"))
        mudar("voltar")
        assertEquals(FocusStyle.VEIL.ordinal, Extras.numero(ctx, bia, -1))
        assertEquals(FocusStyle.LINE.ordinal, Extras.numero(ctx, chave, -1))
    }

    /** Objetivo pelo painel com a página velha: "ligar" com ele já ligado (pela TV) não desliga, e "desligar" não liga. */
    @Test fun objetivoDoPainelDizComoFicaENaoInverte() {
        fun mudar(ligado: Boolean?) = br.paulo.tvlauncher.panel.PainelConfig.mudar(ctx,
            org.json.JSONObject().put("campo", "objetivo").put("valor", "clean").apply { if (ligado != null) put("ligado", ligado) }, true) {}
        SettingsGoals.aplicar(ctx, SettingsGoals.Goal.CLEAN)
        mudar(true); assertEquals(SettingsGoals.Goal.CLEAN, SettingsGoals.ativo(ctx))
        mudar(false); assertEquals(null, SettingsGoals.ativo(ctx))
        mudar(false); assertEquals(null, SettingsGoals.ativo(ctx))
        mudar(null); assertEquals(SettingsGoals.Goal.CLEAN, SettingsGoals.ativo(ctx))   // página antiga: alterna, como antes
    }
}
