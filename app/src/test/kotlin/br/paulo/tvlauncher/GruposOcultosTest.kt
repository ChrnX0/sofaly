package br.paulo.tvlauncher

import android.content.Context
import br.paulo.tvlauncher.family.ControleParental
import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.player.VodFiltro
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * Refatoração G (04/12/2026): as seis telas que montavam VodFiltro.ocultas com os arquivos do player usam
 * PlayerArmazem.gruposOcultos. Ele tem de dar a mesma resposta da conta antiga, com a regra guardada e com uma regra
 * passada à mão.
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34])
class GruposOcultosTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    private val grupos = listOf("Ação", "Adultos +18", "Infantil", "Terror", " Comédia ")

    @Before fun preparar() {
        PlayerArmazem.definirGruposEscondidos(ctx, setOf("Terror"))
        PlayerArmazem.definirGruposLiberados(ctx, emptySet())
        PlayerArmazem.definirParental(ctx, ControleParental.Regras(ligado = true, grupos = setOf("Comédia")))
    }

    private fun contaAntiga(r: ControleParental.Regras) =
        VodFiltro.ocultas(grupos, PlayerArmazem.gruposEscondidos(ctx), PlayerArmazem.gruposLiberados(ctx), r)

    @Test fun mesmaRespostaDaContaAntigaComARegraGuardada() {
        val antiga = contaAntiga(PlayerArmazem.parental(ctx))
        assertEquals(antiga, PlayerArmazem.gruposOcultos(ctx, grupos))
        assertEquals(true, "Terror" in antiga)   // escondida à mão
    }

    @Test fun mesmaRespostaComRegraPassadaAMao() {
        val r = ControleParental.Regras()
        assertEquals(contaAntiga(r), PlayerArmazem.gruposOcultos(ctx, grupos, r))
    }
}
