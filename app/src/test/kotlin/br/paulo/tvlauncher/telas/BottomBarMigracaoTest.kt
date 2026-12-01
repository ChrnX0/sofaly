package br.paulo.tvlauncher.telas

import br.paulo.tvlauncher.home.BottomBar
import br.paulo.tvlauncher.settings.Extras
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/** Tela inicial só barra única (01/12/2026): quem estava em cruz, barra embaixo ou Fileiras passa sozinho para ela. */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34])
class BottomBarMigracaoTest {
    private val ctx get() = org.robolectric.RuntimeEnvironment.getApplication()

    @Test fun todosOsJeitosViramBarraUnica() {
        for (antigo in listOf(0, 1, 3, 9)) {
            Extras.definirNumero(ctx, BottomBar.KEY, antigo)
            BottomBar.migrarParaBarraUnica(ctx)
            assertEquals("jeito $antigo", BottomBar.BARRA_UNICA, Extras.numero(ctx, BottomBar.KEY, -1))
        }
        BottomBar.migrarParaBarraUnica(ctx)   // já na barra única: nada muda
        assertEquals(BottomBar.BARRA_UNICA, Extras.numero(ctx, BottomBar.KEY, -1))
    }

    @Test fun semPrefNadaMuda() {
        BottomBar.migrarParaBarraUnica(ctx)
        assertEquals(BottomBar.BARRA_UNICA, Extras.numero(ctx, BottomBar.KEY, BottomBar.BARRA_UNICA))
    }
}
