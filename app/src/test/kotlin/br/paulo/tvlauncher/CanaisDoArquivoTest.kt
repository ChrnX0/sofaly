package br.paulo.tvlauncher

import br.paulo.tvlauncher.player.FonteTv
import br.paulo.tvlauncher.player.PlayerCarga
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** A lista guardada que não abre não pode derrubar a TV ao vivo: vale como lista vazia. */
class CanaisDoArquivoTest {
    private val fonte = FonteTv("b2", "Lista", FonteTv.TIPO_M3U, "http://lista.invalid/canais.m3u")
    private fun pasta() = java.nio.file.Files.createTempDirectory("canais").toFile().also { it.deleteOnExit() }

    @Test fun jsonRuimVoltaVazio() {
        val f = File(pasta(), "c.json").apply { writeText("{nao eh lista") }
        assertTrue(PlayerCarga.canaisDoArquivo(f, fonte).isEmpty())
    }

    @Test fun arquivoAusenteVoltaVazio() {
        assertTrue(PlayerCarga.canaisDoArquivo(File(pasta(), "nao-existe.json"), fonte).isEmpty())
    }

    @Test fun pastaNoLugarDoArquivoVoltaVazio() {
        val d = File(pasta(), "c.json").apply { mkdirs() }
        assertTrue(PlayerCarga.canaisDoArquivo(d, fonte).isEmpty())
    }

    @Test fun listaBoaContinuaLendo() {
        val f = File(pasta(), "c.json").apply { writeText("""[{"id":"c1","nome":"Um","url":"http://a.invalid/1"}]""") }
        assertEquals(1, PlayerCarga.canaisDoArquivo(f, fonte).size)
    }
}
