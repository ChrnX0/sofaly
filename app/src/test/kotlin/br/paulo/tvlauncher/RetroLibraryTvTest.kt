package br.paulo.tvlauncher

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import java.io.File

/**
 * Checklist (Jogos e emuladores, 03/12/2026), sem a TV: o lado Android da biblioteca retrô (`RetroLibraryTv` não tinha
 * teste; a lógica pura já tem `RetroLibraryTest`). Comando de busca no pen drive, leitura da última busca guardada
 * (a tela Jogos abre sem esperar o pen drive), "jogado por último" e o caso sem RetroArch instalado.
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34])
class RetroLibraryTvTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    private val pen = "/storage/1234-ABCD"

    @Test fun comandoDeBuscaPulaOSelfEAPastaAndroidEProcuraAsExtensoesDeCadaConsole() {
        val c = RetroLibraryTv.comandoBusca()
        assertTrue("sem o /storage/self (duplicaria o interno)", c.contains("*/self) continue"))
        assertTrue("sem a pasta Android (dados de apps)", c.contains("-path '*/Android' -prune"))
        for (ext in listOf("sfc", "smc", "nes", "gba", "iso", "zip", "png", "jpg")) assertTrue(ext, c.contains("-iname '*.$ext'"))
        assertFalse("sem aspas soltas que quebrem o shell", c.count { it == '\'' } % 2 == 1)
    }

    @Test fun semLeituraGuardadaABibliotecaFicaVazia() {
        File(ctx.cacheDir, "retro-library.txt").delete()
        assertTrue(RetroLibraryTv.guardada(ctx).isEmpty())
    }

    @Test fun guardadaMontaOsJogosDaUltimaLeitura() {
        File(ctx.cacheDir, "retro-library.txt").writeText("$pen/Roms/Snes/F-Zero (USA).sfc\n$pen/Roms/Snes/F-Zero (USA).smc\n$pen/Roms/GBA/Metroid.gba\n")
        val j = RetroLibraryTv.guardada(ctx)
        assertEquals(setOf("F-Zero", "Metroid"), j.map { it.nome }.toSet())
    }

    @Test fun ultimaVezLeOQueFoiGravadoEIgnoraLixo() {
        val p = ctx.getSharedPreferences("jogos", Context.MODE_PRIVATE)
        p.edit().remove("retro_ultima").apply()
        assertTrue(RetroLibraryTv.ultimaVez(ctx).isEmpty())
        p.edit().putString("retro_ultima", """{"$pen/a.sfc":1000,"$pen/b.gba":2000}""").apply()
        assertEquals(mapOf("$pen/a.sfc" to 1000L, "$pen/b.gba" to 2000L), RetroLibraryTv.ultimaVez(ctx))
        p.edit().putString("retro_ultima", "não é json").apply()
        assertTrue(RetroLibraryTv.ultimaVez(ctx).isEmpty())
    }

    @Test fun semRetroArchInstaladoAbrirFalhaSemDerrubarENaoMarcaComoJogado() {
        val p = ctx.getSharedPreferences("jogos", Context.MODE_PRIVATE)
        p.edit().remove("retro_ultima").apply()
        File(ctx.cacheDir, "retro-library.txt").writeText("$pen/Roms/Snes/F-Zero (USA).sfc\n")
        val jogo = RetroLibraryTv.guardada(ctx).single()
        assertEquals(RetroLibraryTv.Resultado.FALHOU, RetroLibraryTv.abrir(ctx, jogo))
        assertTrue(RetroLibraryTv.ultimaVez(ctx).isEmpty())
    }

    /** Disco com .cue: o cue é lido e copiado junto com cada arquivo que cita; se um falhar, nada abre. */
    @Test fun cueCopiaTambemOsArquivosQueCita() {
        val antes = TvShell.runner
        val comandos = mutableListOf<String>()
        var falhaEm: String? = null
        TvShell.runner = object : TvShell.Runner {
            override fun run(ctx: Context, cmd: String, timeoutMs: Long): String? {
                comandos += cmd
                return when {
                    cmd.startsWith("cat ") -> "FILE \"Crash (Track 1).bin\" BINARY\nFILE \"Crash (Track 2).bin\" BINARY\n"
                    falhaEm != null && cmd.contains(falhaEm!!) -> ""
                    else -> "ok\n"
                }
            }
            override fun ensure(ctx: Context, reason: String, evenIfFine: Boolean) {}
            override fun checkAndHeal(ctx: Context, timeoutMs: Long): List<String>? = emptyList()
        }
        try {
            val o = "$pen/PSX/Crash.cue"
            val d = "$pen/Android/data/com.retroarch/files/sofaly/Crash.cue"
            assertTrue(RetroLibraryTv.copiarComAcompanhantes(ctx, o, d))
            val copias = comandos.filter { it.startsWith("mkdir") }
            assertEquals(3, copias.size)
            assertTrue(copias[1], copias[1].contains("cp '$pen/PSX/Crash (Track 1).bin' '$pen/Android/data/com.retroarch/files/sofaly/Crash (Track 1).bin.sofaly-part'"))
            assertTrue(copias[2], copias[2].contains("Crash (Track 2).bin"))

            comandos.clear(); falhaEm = "Track 2"
            assertFalse(RetroLibraryTv.copiarComAcompanhantes(ctx, o, d))

            // Jogo de um arquivo só não lê nada: uma cópia.
            comandos.clear(); falhaEm = null
            assertTrue(RetroLibraryTv.copiarComAcompanhantes(ctx, "$pen/Snes/A.sfc", "$pen/Android/data/com.retroarch/files/sofaly/A.sfc"))
            assertEquals(1, comandos.size)
        } finally { TvShell.runner = antes }
    }
}
