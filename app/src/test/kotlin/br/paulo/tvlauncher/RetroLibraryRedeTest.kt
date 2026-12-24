package br.paulo.tvlauncher

import br.paulo.tvlauncher.panel.PastaArquivos
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream

/** A varredura das contas "Na rede" para a tela Jogos: o que entra, o que fica de fora e os tetos. */
class RetroLibraryRedeTest {
    /** Servidor falso: `arquivos` (caminho -> bytes); `quebradas` = pastas que dão erro ao listar. */
    private class Falsa(val arquivos: Map<String, Int>, val quebradas: Set<String> = emptySet()) : PastaArquivos {
        var listagens = 0
        override fun listar(caminho: String): List<PastaArquivos.Item> {
            listagens++
            if (caminho in quebradas) throw IOException("sem acesso")
            val base = if (caminho.isEmpty()) "" else "$caminho/"
            val filhos = arquivos.keys.filter { it.startsWith(base) }.map { it.removePrefix(base) }
            if (filhos.isEmpty() && caminho.isNotEmpty() && caminho !in pastasDe()) throw IOException("não existe")
            return filhos.map { it.substringBefore('/') }.distinct().map { nome ->
                val arq = arquivos[base + nome]
                if (arq != null) PastaArquivos.Item(nome, false, arq.toLong()) else PastaArquivos.Item(nome, true, 0)
            }
        }
        private fun pastasDe() = arquivos.keys.flatMap { c -> c.split('/').dropLast(1).runningReduce { a, b -> "$a/$b" } }.toSet()
        override fun tamanho(caminho: String) = (arquivos[caminho] ?: 0).toLong()
        override fun ler(caminho: String, posicao: Long): InputStream = ByteArrayInputStream(ByteArray(arquivos[caminho] ?: 0))
        override fun close() {}
    }

    private fun fs(vararg c: String) = Falsa(c.associateWith { 10 })

    @Test fun achaOsJogosEmQualquerSubpastaEIgnoraORestoEOLixo() {
        val v = RetroLibraryRede.varrer(fs(
            "Roms/Snes/F-Zero.sfc", "Roms/GBA/Metroid.gba", "Roms/PSX/Crash.cue", "Roms/PSX/Crash.bin",
            "Filmes/filme.mkv", "Roms/leia-me.txt", ".Trash/Roms/Snes/X.sfc", "@Recycle/Roms/Snes/Y.sfc",
            "\$RECYCLE.BIN/Roms/Snes/Z.sfc", "System Volume Information/Roms/Snes/W.sfc",
        ), "")
        assertEquals(setOf("Roms/Snes/F-Zero.sfc", "Roms/GBA/Metroid.gba", "Roms/PSX/Crash.cue", "Roms/PSX/Crash.bin"), v.arquivos.toSet())
        assertFalse(v.cortada); assertFalse(v.falhou)
    }

    @Test fun comecaNaPastaDeInicioDaConta() {
        val v = RetroLibraryRede.varrer(fs("Roms/Snes/A.sfc", "Outra/Snes/B.sfc"), "Roms")
        assertEquals(listOf("Roms/Snes/A.sfc"), v.arquivos)
    }

    @Test fun subpastaComErroEPuladaEARaizComErroEFalha() {
        val parcial = RetroLibraryRede.varrer(Falsa(mapOf("Roms/Snes/A.sfc" to 1, "Roms/GBA/B.gba" to 1), quebradas = setOf("Roms/Snes")), "")
        assertEquals(listOf("Roms/GBA/B.gba"), parcial.arquivos); assertFalse(parcial.falhou)
        val fora = RetroLibraryRede.varrer(Falsa(emptyMap(), quebradas = setOf("")), "")
        assertTrue(fora.falhou); assertTrue(fora.arquivos.isEmpty())
    }

    @Test fun tetoDePastasCortaEAvisa() {
        val muitas = (0 until RetroLibraryRede.MAX_PASTAS + 50).map { "p$it/J$it.sfc" }
        val f = fs(*muitas.toTypedArray())
        val v = RetroLibraryRede.varrer(f, "")
        assertTrue(v.cortada)
        assertTrue("não passa do teto de pastas", f.listagens <= RetroLibraryRede.MAX_PASTAS)
        assertTrue(v.arquivos.isNotEmpty())
    }

    @Test fun tetoDeNiveisNaoDesceParaSempre() {
        val fundo = (1..RetroLibraryRede.MAX_NIVEIS + 3).joinToString("/") { "n$it" } + "/Snes/Fundo.sfc"
        val v = RetroLibraryRede.varrer(fs(fundo, "Snes/Raso.sfc"), "")
        assertEquals(listOf("Snes/Raso.sfc"), v.arquivos); assertTrue(v.cortada)
    }

    @Test fun tetoDeTempoParaComORelogioFalso() {
        var agora = 0L
        val f = fs("a/Snes/A.sfc", "b/Snes/B.sfc", "c/Snes/C.sfc")
        val v = RetroLibraryRede.varrer(f, "") { agora.also { agora += RetroLibraryRede.MAX_MS / 2 } }
        assertTrue(v.cortada)
        assertTrue("parou antes de ver tudo", f.listagens < 7)
    }

    /** 24/12/2026: com uma pasta funda demais (ou um NAS acima dos tetos), a primeira lista valia para sempre. */
    @Test fun jogoNovoApareceMesmoComPastaFundaDemais() {
        val fundo = (1..RetroLibraryRede.MAX_NIVEIS + 3).joinToString("/") { "n$it" } + "/Snes/Fundo.sfc"
        val v = RetroLibraryRede.varrer(fs(fundo, "Snes/Novo.sfc"), "")
        assertTrue(v.cortada); assertFalse(v.semTempo)
        assertEquals("o novo entra e o apagado sai", listOf("Snes/Novo.sfc"), RetroLibraryRede.juntar(v, listOf("Snes/Apagado.sfc")))
    }

    @Test fun semTempoDeVerTudoSomaENaoTroca() {
        var agora = 0L
        val v = RetroLibraryRede.varrer(fs("Snes/Novo.sfc", "a/b/c/Snes/Velho.sfc"), "") { agora.also { agora += RetroLibraryRede.MAX_MS / 3 } }
        assertTrue(v.semTempo)
        assertEquals(setOf("Snes/Novo.sfc", "a/b/c/Snes/Velho.sfc"), RetroLibraryRede.juntar(v, listOf("a/b/c/Snes/Velho.sfc")).toSet())
        assertEquals("fora do ar: fica a guardada", listOf("x"), RetroLibraryRede.juntar(null, listOf("x")))
    }

    @Test fun nomeComBarraNaoEscapaDaPasta() {
        val falsa = object : PastaArquivos {
            override fun listar(caminho: String) = listOf(PastaArquivos.Item("../../etc/Snes.sfc", false, 1), PastaArquivos.Item("ok/x\\y.sfc", false, 1), PastaArquivos.Item("Bom.sfc", false, 1))
            override fun tamanho(caminho: String) = 1L
            override fun ler(caminho: String, posicao: Long): InputStream = ByteArrayInputStream(ByteArray(1))
            override fun close() {}
        }
        assertEquals(listOf("Bom.sfc"), RetroLibraryRede.varrer(falsa, "").arquivos)
    }
}
