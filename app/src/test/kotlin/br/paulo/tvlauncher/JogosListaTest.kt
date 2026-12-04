package br.paulo.tvlauncher

import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.ResolveInfo
import br.paulo.tvlauncher.games.Jogos
import br.paulo.tvlauncher.games.JogosTv
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * Categoria Jogar na tela inicial (checklist 267, 278, 532): quais apps da TV entram na lista de Jogos. Entra o que
 * declara ser jogo e o que a pessoa marcou; sai o que ela tirou e o próprio launcher. Não verificado: os cartões
 * desenhados na HOME e os apps de uma TV de verdade.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class JogosListaTest {
    private val ctx get() = RuntimeEnvironment.getApplication()

    private fun instala(pacote: String, rotulo: String, categoria: Int) {
        val ai = ApplicationInfo().apply { packageName = pacote; category = categoria; name = pacote }
        val ati = ActivityInfo().apply { packageName = pacote; name = "$pacote.Main"; applicationInfo = ai; labelRes = 0; nonLocalizedLabel = rotulo }
        val ri = ResolveInfo().apply { activityInfo = ati; nonLocalizedLabel = rotulo }
        shadowOf(ctx.packageManager).addResolveInfoForIntent(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER), ri)
    }

    @Test fun entraQuemDeclaraJogoEQuemAPessoaMarcouSaiQuemElaTirouEOProprioLauncher() {
        instala("t.jogo.declarado", "Zebra Run", ApplicationInfo.CATEGORY_GAME)
        instala("t.app.video", "Cinema", ApplicationInfo.CATEGORY_VIDEO)
        instala("t.app.marcado", "Alfa Emu", ApplicationInfo.CATEGORY_VIDEO)
        instala("t.jogo.tirado", "Beta Game", ApplicationInfo.CATEGORY_GAME)
        instala(ctx.packageName, "Sofaly", ApplicationInfo.CATEGORY_GAME)
        JogosTv.escolher(ctx, "t.app.marcado", Jogos.Grupo.RETRO.name)
        JogosTv.escolher(ctx, "t.jogo.tirado", Jogos.FORA)

        val lista = JogosTv.listar(ctx)
        assertEquals("por nome, sem o launcher nem o que saiu", listOf("Alfa Emu", "Zebra Run"), lista.map { it.nome })
        assertEquals(Jogos.Grupo.RETRO, lista.first { it.pacote == "t.app.marcado" }.grupo)
        assertEquals("quem só declara vai para Jogos da TV", Jogos.Grupo.TV, lista.first { it.pacote == "t.jogo.declarado" }.grupo)
        assertTrue(JogosTv.ehJogo(ctx, "t.app.marcado"))
        assertFalse(JogosTv.ehJogo(ctx, "t.jogo.tirado"))
        assertFalse(JogosTv.ehJogo(ctx, "t.app.video"))
    }

    @Test fun voltarAoAutomaticoDevolveOJogoQueFoiTirado() {
        instala("t.jogo.voltou", "Gama", ApplicationInfo.CATEGORY_GAME)
        JogosTv.escolher(ctx, "t.jogo.voltou", Jogos.FORA)
        assertTrue(JogosTv.listar(ctx).none { it.pacote == "t.jogo.voltou" })
        JogosTv.escolher(ctx, "t.jogo.voltou", null)
        assertTrue(JogosTv.listar(ctx).any { it.pacote == "t.jogo.voltou" })
    }
}
