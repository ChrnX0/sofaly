package br.paulo.tvlauncher

import br.paulo.tvlauncher.RetroLibrary.Console
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RetroLibraryTest {
    private val pen = "/storage/8991-1F25"

    @Test fun consolePelaExtensaoOuPasta() {
        assertEquals(Console.SNES, RetroLibrary.console("$pen/Games/Retro-Arch/Roms/Snes/F/F-Zero (USA).sfc"))
        assertEquals(Console.SNES, RetroLibrary.console("$pen/Jogos/Super Mario World.smc"))   // extensão exclusiva vence
        assertEquals(Console.PS1, RetroLibrary.console("$pen/Roms/PSX/Crash.bin"))
        assertEquals(Console.MD, RetroLibrary.console("$pen/Roms/Mega_Drive/Sonic.zip"))
        assertNull(RetroLibrary.console("$pen/Roms/Crash.bin"))     // genérica sem pasta do console
        assertNull(RetroLibrary.console("$pen/Filmes/filme.mkv"))
    }

    @Test fun markdownNaoViraJogoDeMegaDrive() {
        assertNull(RetroLibrary.console("$pen/Docs/LEIAME.md"))
        assertNull(RetroLibrary.console("$pen/Roms/Snes/README.md"))
        assertEquals(Console.MD, RetroLibrary.console("$pen/Roms/Mega_Drive/Sonic.md"))
        assertEquals(Console.MD, RetroLibrary.console("$pen/Roms/Genesis/Sonic.gen"))
        assertTrue(RetroLibrary.montar("$pen/Docs/README.md\n").isEmpty())
    }

    @Test fun nomeLimpo() {
        assertEquals("Super Mario World", RetroLibrary.nomeLimpo("/x/Super Mario World (USA) [!].sfc"))
        assertEquals("The Legend of Zelda - A Link to the Past",
            RetroLibrary.nomeLimpo("/x/Legend of Zelda, The - A Link to the Past (USA).sfc"))
        assertEquals("Donkey Kong Country", RetroLibrary.nomeLimpo("/x/Donkey_Kong_Country (Rev 1).smc"))
    }

    /** Nomes reais do pen drive da Sala (21/11/2026). */
    @Test fun nomesDoPenDriveDaSala() {
        assertEquals("The Lion King", RetroLibrary.nomeLimpo("/s/Lion King The.smc"))
        assertEquals("The Jungle Book", RetroLibrary.nomeLimpo("/s/Jungle Book, The.sfc"))
        assertEquals("Knights of the Round", RetroLibrary.nomeLimpo("/s/Knights of the Round .sfc.sfc"))
        assertEquals("Batman Returns", RetroLibrary.nomeLimpo("/s/Batman Returns (BR.sfc"))
        assertEquals("The Great Circus Mystery Starring Mickey & Minnie",
            RetroLibrary.nomeLimpo("/s/Great Circus Mystery Starring Mickey & Minnie, The (USA) (PT-BR).smc"))
        assertEquals("Super Mario World 2025", RetroLibrary.nomeLimpo("/s/Super Mario World 2025 (PT-BR) .sfc"))
        assertTrue(RetroLibrary.portugues("/s/Gradius III (USA) (PT-BR).smc"))
        assertTrue(RetroLibrary.portugues("/s/Beauty and the Beast (BR-U).sfc"))
        assertTrue(!RetroLibrary.portugues("/s/Brain Lord.smc"))
        // Mesmo jogo em .sfc e .smc (Super Castlevania IV na Sala) fica um só; arquivo sem extensão fica de fora.
        val j = RetroLibrary.montar("$pen/Snes/S/Super Castlevania IV.sfc\n$pen/Snes/S/Super Castlevania IV.smc\n" +
            "$pen/Snes/F/F-zero\n$pen/System Volume Information/WPSettings.dat")
        assertEquals(listOf("Super Castlevania IV"), j.map { it.nome })
    }

    @Test fun montarTiraRepetidosEPreferRegiao() {
        val find = listOf(
            "$pen/Roms/Snes/Super Mario World (Japan).sfc",
            "$pen/Roms/Snes/Super Mario World (USA).smc",
            "$pen/Roms/Snes/Super Mario World (USA).png",
            "$pen/Roms/Snes/Aladdin.sfc",
            "$pen/Roms/Snes/._Aladdin.sfc",
            "$pen/Android/data/com.retroarch/files/sofaly/Aladdin.sfc",
            "$pen/Roms/GBA/Pokemon.gba",
            "$pen/Roms/leia-me.txt",
        ).joinToString("\r\n")
        val jogos = RetroLibrary.montar(find)
        assertEquals(listOf("Aladdin", "Super Mario World", "Pokemon"), jogos.map { it.nome })
        val mario = jogos[1]
        assertTrue(mario.caminho.endsWith("(USA).smc"))
        assertEquals("$pen/Roms/Snes/Super Mario World (USA).png", mario.capa)
        assertEquals(listOf(Console.SNES to 2, Console.GBA to 1), RetroLibrary.porConsole(jogos))
    }

    @Test fun continuarPelaUltimaVez() {
        val jogos = RetroLibrary.montar("/a/snes/A.sfc\n/a/snes/B.sfc\n/a/snes/C.sfc")
        val r = RetroLibrary.continuar(jogos, mapOf("/a/snes/C.sfc" to 20L, "/a/snes/A.sfc" to 10L))
        assertEquals(listOf("C", "A"), r.map { it.nome })
    }

    @Test fun destinoNoMesmoPenDrive() {
        assertEquals("$pen/Android/data/com.retroarch/files/sofaly/F-Zero (USA).sfc",
            RetroLibrary.destinoNoEmulador("$pen/Roms/Snes/F-Zero (USA).sfc"))
        assertEquals("/storage/emulated/0/Android/data/com.retroarch/files/sofaly/x.gba",
            RetroLibrary.destinoNoEmulador("/storage/emulated/0/Roms/x.gba"))
        assertNull(RetroLibrary.destinoNoEmulador("/data/local/tmp/x.gba"))
    }

    @Test fun comandosDeCopiaProtegemAspas() {
        val c = RetroLibrary.comandoIniciar("/a/Jogo's (USA).sfc", "/b/Jogo's (USA).sfc")
        assertTrue(c, c.startsWith("mkdir -p '/b'"))
        // O comando interno vai todo entre aspas, então cada aspa do nome aparece escapada duas vezes.
        assertTrue(c, c.contains("Jogo"))
        assertTrue(RetroLibrary.comandoTamanhos(listOf("/a/x's.sfc", "/a/y.bin")).contains("'/a/x'\\''s.sfc' '/a/y.bin'"))
    }

    /** Cópia cortada no meio nunca vira o jogo: o `cp` escreve no temporário e só o `mv` final (tamanho conferido) dá o nome certo. */
    @Test fun copiaPassaPeloTemporarioEsoRenomeiaComOTamanhoCerto() {
        val ini = RetroLibrary.comandoIniciar("/a/x.sfc", "/b/x.sfc")
        assertTrue(ini, ini.contains("exec cp") && ini.contains("x.sfc.sofaly-part"))
        assertTrue("roda em segundo plano", ini.contains("nohup sh -c") && ini.contains("&"))
        assertTrue("limpa o resto de uma cópia anterior", ini.contains("rm -f '/b/x.sfc.sofaly-part'"))
        val fim = RetroLibrary.comandoFinalizar("/a/x.sfc", "/b/x.sfc")
        val confere = fim.indexOf("[ \$(stat -c %s '/b/x.sfc.sofaly-part') = \$(stat -c %s '/a/x.sfc') ]")
        val mv = fim.indexOf("mv -f '/b/x.sfc.sofaly-part' '/b/x.sfc'")
        assertTrue(fim, confere in 0 until mv)
        assertTrue("tamanho errado apaga o temporário", fim.contains("|| { rm -f '/b/x.sfc.sofaly-part'"))
        // O temporário não pode aparecer na biblioteca como se fosse jogo.
        assertTrue(RetroLibrary.montar("$pen/Snes/x.sfc.sofaly-part").isEmpty())
    }

    @Test fun cancelarMataOCpEApagaOTemporario() {
        val c = RetroLibrary.comandoCancelar("/b/x.sfc")
        assertTrue(c, c.contains("kill") && c.contains("rm -f '/b/x.sfc.sofaly-part'"))
    }

    @Test fun soMataEDizQueRodaSeOProcessoForOCpDestaCopia() {
        // O número do processo fica num arquivo: se o cp acabou e outro processo ficou com o número, nada vale para ele.
        val cancelar = RetroLibrary.comandoCancelar("/b/x.sfc")
        val estado = RetroLibrary.comandoEstado("/b/x.sfc")
        for (c in listOf(cancelar, estado)) {
            assertTrue(c, c.contains("/proc/\"\$1\"/cmdline"))
            assertTrue("compara com o temporário desta cópia", c.contains("grep -qxF -- '/b/x.sfc.sofaly-part'"))
            assertTrue("número só com dígitos", c.contains("''|*[!0-9]*) return 1"))
        }
        assertTrue(cancelar, cancelar.indexOf("ehcp \"\$p\" && kill") > cancelar.indexOf("ehcp() {"))
        assertFalse("sem kill solto", cancelar.contains("kill \$(cat"))
        assertFalse("não basta existir /proc/N", estado.contains("-d /proc/"))
    }

    @Test fun lerEstadoETamanhosEPercentual() {
        val e = RetroLibrary.lerEstado("run\r\n1234\r\n")!!
        assertTrue(e.rodando); assertEquals(1234L, e.copiado)
        assertFalse(RetroLibrary.lerEstado("fim\n0\n")!!.rodando)
        assertNull(RetroLibrary.lerEstado("lixo\n5\n")); assertNull(RetroLibrary.lerEstado("run\n")); assertNull(RetroLibrary.lerEstado(null))
        assertEquals(listOf(10L, 20L), RetroLibrary.lerTamanhos("10\r\n20\n"))
        assertEquals(50, RetroLibrary.percentual(50, 100)); assertEquals(100, RetroLibrary.percentual(300, 100)); assertEquals(0, RetroLibrary.percentual(5, 0))
    }

    @Test fun cueVenceOutroFormatoDoMesmoJogo() {
        val j = RetroLibrary.montar("$pen/PSX/Crash.iso\n$pen/PSX/Crash.cue\n$pen/PSX/Crash.bin")
        assertEquals(listOf("$pen/PSX/Crash.cue"), j.map { it.caminho })
    }

    @Test fun arquivosDoCueSoDentroDaPasta() {
        val cue = "\uFEFFFILE \"Crash (Track 1).bin\" BINARY\r\n  TRACK 01 MODE2/2352\r\n    INDEX 01 00:00:00\r\n" +
            "FILE \"Crash (Track 2).bin\" BINARY\r\nfile Audio/t3.bin BINARY\r\nFILE \"Crash (Track 1).bin\" BINARY\r\n" +
            "FILE \"../fora.bin\" BINARY\r\nFILE \"/etc/passwd\" BINARY\r\nFILE \"Sub\\t4.bin\" BINARY\r\n"
        assertEquals(listOf("Crash (Track 1).bin", "Crash (Track 2).bin", "Audio/t3.bin", "Sub/t4.bin"), RetroLibrary.arquivosDoCue(cue))
        assertTrue(RetroLibrary.arquivosDoCue("REM só comentário").isEmpty())
    }

    @Test fun extrasDoRetroArch() {
        // Pasta real da Sala (21/11/2026): os núcleos da Play ficam em lib/arm do app, como lib<nucleo>.so.
        val e = RetroLibrary.extrasRetroArch("/x/a.sfc", "snes9x", "/data/app/~~x/com.retroarch-y/lib/arm")
        assertEquals("/data/app/~~x/com.retroarch-y/lib/arm/libsnes9x.so", e["LIBRETRO"])
        assertNull(e["CONFIGFILE"])
        assertEquals("/x/a.sfc", e["ROM"])
    }

    /** Módulos reais do RetroArch da Play na Sala (21/11/2026): pega o primeiro núcleo instalado da lista do console. */
    @Test fun nucleoPelosModulosInstalados() {
        val sala = listOf("config.armeabi_v7a", "core_bsnes", "core_bsnes.config.armeabi_v7a", "core_snes9x",
            "core_snes9x.config.armeabi_v7a", "core_picodrive", "core_mgba")
        assertEquals("snes9x", RetroLibrary.nucleoInstalado(Console.SNES, sala))
        assertEquals("picodrive", RetroLibrary.nucleoInstalado(Console.MD, sala))      // sem genesis_plus_gx: o próximo
        assertEquals("mgba", RetroLibrary.nucleoInstalado(Console.GB, sala))
        assertNull(RetroLibrary.nucleoInstalado(Console.PS1, sala))                    // nenhum: baixar no RetroArch
        assertNull(RetroLibrary.nucleoInstalado(Console.SNES, listOf("core_snes9x.config.armeabi_v7a")))
    }

    // ---------------------------------------------------------------- jogos de pastas da rede

    @Test fun caminhoDeRedeVaiEVolta() {
        val c = RetroLibrary.caminhoRede("a1", "Roms/Snes/F-Zero.sfc")
        assertEquals("rede://a1/Roms/Snes/F-Zero.sfc", c)
        assertTrue(RetroLibrary.ehRede(c)); assertFalse(RetroLibrary.ehRede("$pen/Roms/Snes/F-Zero.sfc"))
        val a = RetroLibrary.lerRede(c)!!
        assertEquals("a1", a.contaId); assertEquals("Roms/Snes/F-Zero.sfc", a.relativo)
        assertNull(RetroLibrary.lerRede("$pen/x.sfc"))
        assertNull(RetroLibrary.lerRede("rede://a1"))       // sem caminho
        assertNull(RetroLibrary.lerRede("rede://a1/"))
        assertNull(RetroLibrary.lerRede("rede:///x.sfc"))   // sem conta
    }

    /** O id da conta não pode virar "pasta de console": console e nome vêm do caminho dentro da conta. */
    @Test fun montarRedeUsaOCaminhoDentroDaContaEIgnoraLixo() {
        val jogos = RetroLibrary.montarRede(listOf(
            RetroLibrary.ArquivoRede("psx", "Roms/Snes/F-Zero (USA).sfc"),     // id "psx" não muda o console
            RetroLibrary.ArquivoRede("psx", "Roms/PSX/Crash.cue"),
            RetroLibrary.ArquivoRede("psx", "Roms/PSX/Crash.bin"),             // mesmo jogo: fica o .cue
            RetroLibrary.ArquivoRede("psx", "Filmes/filme.mkv"),
            RetroLibrary.ArquivoRede("psx", ".lixo/Roms/Snes/X.sfc"),
            RetroLibrary.ArquivoRede("psx", "Roms/Snes/._F-Zero.sfc"),
            RetroLibrary.ArquivoRede("psx", "Roms/Snes/Quebra\nLinha.sfc"),
        ))
        assertEquals(listOf("F-Zero" to Console.SNES, "Crash" to Console.PS1).sortedBy { it.second.ordinal }, jogos.map { it.nome to it.console })
        assertEquals("rede://psx/Roms/PSX/Crash.cue", jogos.first { it.nome == "Crash" }.caminho)
        assertTrue(jogos.all { it.capa == null })
    }

    @Test fun unirDeixaACopiaLocalVencerEOrdena() {
        val local = RetroLibrary.montar("$pen/Roms/Snes/F-Zero.sfc")
        val rede = RetroLibrary.montarRede(listOf(
            RetroLibrary.ArquivoRede("c", "Roms/Snes/F-Zero.sfc"), RetroLibrary.ArquivoRede("c", "Roms/GBA/Metroid.gba")))
        val todos = RetroLibrary.unir(local, rede)
        assertEquals(2, todos.size)
        assertEquals("$pen/Roms/Snes/F-Zero.sfc", todos.first { it.nome == "F-Zero" }.caminho)   // a local, sem baixar
        assertEquals("rede://c/Roms/GBA/Metroid.gba", todos.first { it.nome == "Metroid" }.caminho)
        assertEquals(local, RetroLibrary.unir(local, emptyList()))
    }

    /** O mover do download: temporário com o nome do jogo só depois do tamanho conferido; falha apaga o que sobrou. */
    @Test fun comandoMoverConferePeloTamanhoAntesDoNomeFinal() {
        val c = RetroLibrary.comandoMoverDoApp("/app/files/rede-tmp/A.sfc.sofaly-part", "$pen/x/A.sfc", 1234)
        assertTrue(c.startsWith("mkdir -p '$pen/x'"))
        assertTrue(c.contains("[ \"\$(stat -c %s '$pen/x/A.sfc.sofaly-part')\" = 1234 ]"))
        assertTrue("o nome final vem depois da conferência", c.indexOf("= 1234") < c.indexOf("mv -f '$pen/x/A.sfc.sofaly-part' '$pen/x/A.sfc'"))
        assertTrue(c.endsWith("|| { rm -f '$pen/x/A.sfc.sofaly-part' '/app/files/rede-tmp/A.sfc.sofaly-part'; }"))
    }
}
