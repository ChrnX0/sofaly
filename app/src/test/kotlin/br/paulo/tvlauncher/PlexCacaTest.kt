package br.paulo.tvlauncher

import br.paulo.tvlauncher.player.Plex
import org.junit.Assert.assertTrue
import org.junit.Test

class PlexCacaTest {
    @Test fun lerCodigoRejeitaCodeNullNoJson() {
        assertTrue(runCatching { Plex.lerCodigo("""{"id":123,"code":null,"expiresIn":900}""") }.isFailure)
    }
}
