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
import br.paulo.tvlauncher.panel.PastaArquivos
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream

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

    /** Shell falso: `tam` = tamanho de cada arquivo da origem; a cópia "cresce" 40% a cada pergunta de estado. */
    private class ShellFalso(val tam: Map<String, Long>) : TvShell.Runner {
        val comandos = mutableListOf<String>()
        var falhaIniciarEm: String? = null
        var cancelarNaPergunta = Int.MAX_VALUE
        var congelado = false
        var copiado = 0L; var total = 0L; var perguntas = 0; var existentes = mapOf<String, Long>()
        var saidaBusca = ""
        val movidos = mutableListOf<String>()
        var falhaMoverEm: String? = null
        override fun run(ctx: Context, cmd: String, timeoutMs: Long): String? {
            comandos += cmd
            return when {
                cmd.startsWith("for v in") -> saidaBusca
                cmd.startsWith("cat ") -> "FILE \"Crash (Track 1).bin\" BINARY\nFILE \"Crash (Track 2).bin\" BINARY\n"
                cmd.startsWith("stat -c %s '") && !cmd.contains("||") -> tam.entries.filter { cmd.contains("'${it.key}'") }.sortedBy { cmd.indexOf("'${it.key}'") }.joinToString("\n") { it.value.toString() }
                cmd.startsWith("[ -f ") -> (existentes.entries.firstOrNull { cmd.contains("'${it.key}'") }?.value ?: -1L).toString()
                cmd.startsWith("mkdir -p") && cmd.contains(" mv -f ") -> {   // entrega do download (comandoMoverDoApp)
                    val destino = Regex("""mv -f '[^']+' '([^']+)'(?= &&| \|\|)""").findAll(cmd).last().groupValues[1]
                    movidos += destino
                    if (falhaMoverEm != null && cmd.contains(falhaMoverEm!!)) "" else "ok\n" }
                cmd.startsWith("mkdir") -> { copiado = 0; total = tam.entries.first { cmd.contains("'${it.key}'") }.value; perguntas = 0
                    if (falhaIniciarEm != null && cmd.contains(falhaIniciarEm!!)) "" else "ok\n" }
                cmd.contains("&& kill") -> "ok\n"   // cancelar (começa com "p=" como o estado: o kill vem depois do ehcp)
                cmd.startsWith("p=") -> { perguntas++; if (!congelado) copiado = minOf(total, copiado + total * 4 / 10)
                    "${if (copiado < total) "run" else "fim"}\n$copiado\n" }
                cmd.startsWith("{ [") -> "ok\n"
                else -> ""
            }
        }
        override fun ensure(ctx: Context, reason: String, evenIfFine: Boolean) {}
        override fun checkAndHeal(ctx: Context, timeoutMs: Long): List<String>? = emptyList()
    }

    private val dest = "$pen/Android/data/com.retroarch/files/sofaly"

    private fun <T> comShell(sh: ShellFalso, bloco: () -> T): T {
        val antes = TvShell.runner; val passo = RetroLibraryTv.passoMs
        TvShell.runner = sh; RetroLibraryTv.passoMs = 1
        try { return bloco() } finally { TvShell.runner = antes; RetroLibraryTv.passoMs = passo }
    }

    private val aviso = "${RetroLibraryTv.AVISO_CORTADA}: o comando passou de 40 s]\n"

    /** Busca que estoura o prazo devolve só um pedaço: com leitura guardada, ela fica e o cache não muda. */
    @Test fun buscaCortadaNaoSubstituiALeituraGuardada() {
        val guardado = "$pen/Roms/Snes/A.sfc\n$pen/Roms/Snes/B.sfc\n$pen/Roms/GBA/C.gba\n"
        File(ctx.cacheDir, "retro-library.txt").writeText(guardado)
        val sh = ShellFalso(emptyMap()); sh.saidaBusca = aviso + "$pen/Roms/Snes/A.sfc\n"
        assertEquals(null, comShell(sh) { RetroLibraryTv.ler(ctx) })
        assertEquals(guardado, File(ctx.cacheDir, "retro-library.txt").readText())
        assertEquals(3, RetroLibraryTv.guardada(ctx).size)
    }

    /** Sem nada guardado o pedaço serve, sem a última linha (pode estar pela metade) e sem ir para o cache. */
    @Test fun buscaCortadaSemGuardadaMostraOPedacoSemAUltimaLinhaENaoGrava() {
        File(ctx.cacheDir, "retro-library.txt").delete()
        val sh = ShellFalso(emptyMap()); sh.saidaBusca = aviso + "$pen/Roms/Snes/A.sfc\n$pen/Roms/Snes/B.sf"
        val lidos = comShell(sh) { RetroLibraryTv.ler(ctx) }!!
        assertEquals(listOf("A"), lidos.map { it.nome })
        assertFalse(File(ctx.cacheDir, "retro-library.txt").exists())
    }

    /** Busca inteira continua indo para o cache e para a lista. */
    @Test fun buscaInteiraGravaNoCache() {
        File(ctx.cacheDir, "retro-library.txt").delete()
        val sh = ShellFalso(emptyMap()); sh.saidaBusca = "$pen/Roms/Snes/A.sfc\n$pen/Roms/GBA/C.gba"
        assertEquals(2, comShell(sh) { RetroLibraryTv.ler(ctx) }!!.size)
        assertEquals(2, RetroLibraryTv.guardada(ctx).size)
    }

    /** O aviso do shell (`:adb`) e o texto aqui têm de começar igual, senão a proteção acima deixa de valer. */
    @Test fun avisoDoShellComecaComOQueAquiSeProcura() {
        val fonte = CodeSource.file("ServidorShizuku.kt").readText()
        assertTrue(fonte.contains("\"${RetroLibraryTv.AVISO_CORTADA}: o comando passou de"))
    }

    /** Disco com .cue: copia cue + cada arquivo citado, com progresso que só cresce e termina em 100. */
    @Test fun cueCopiaTambemOsArquivosQueCitaComProgresso() {
        val sh = ShellFalso(mapOf("$pen/PSX/Crash.cue" to 100L, "$pen/PSX/Crash (Track 1).bin" to 1000L, "$pen/PSX/Crash (Track 2).bin" to 900L))
        val vistos = mutableListOf<Int>()
        assertTrue(comShell(sh) { RetroLibraryTv.copiarComAcompanhantes(ctx, "$pen/PSX/Crash.cue", "$dest/Crash.cue", { vistos += it }) })
        assertEquals(3, sh.comandos.count { it.startsWith("mkdir") })
        assertTrue(sh.comandos.any { it.startsWith("mkdir") && it.contains("Crash (Track 2).bin.sofaly-part") })
        assertEquals(3, sh.comandos.count { it.startsWith("{ [") })   // um "finalizar" por arquivo
        assertEquals(vistos.sorted(), vistos)
        assertEquals(100, vistos.last())
    }

    /** Cancelar no meio: para o cp, apaga o temporário e devolve false sem finalizar nada. */
    @Test fun cancelarNoMeioParaEApagaOTemporario() {
        val sh = ShellFalso(mapOf("$pen/Snes/A.sfc" to 1000L))
        var n = 0
        assertFalse(comShell(sh) { RetroLibraryTv.copiarComAcompanhantes(ctx, "$pen/Snes/A.sfc", "$dest/A.sfc", {}, { ++n > 1 }) })
        assertTrue(sh.comandos.any { it.contains("&& kill") })
        assertTrue(sh.comandos.none { it.startsWith("{ [") })
    }

    /** Jogo já copiado antes (mesmo tamanho): não copia de novo. */
    @Test fun jogoJaPresenteNaoCopiaDeNovo() {
        val sh = ShellFalso(mapOf("$pen/Snes/A.sfc" to 1000L)); sh.existentes = mapOf("$dest/A.sfc" to 1000L)
        assertTrue(comShell(sh) { RetroLibraryTv.copiarComAcompanhantes(ctx, "$pen/Snes/A.sfc", "$dest/A.sfc") })
        assertTrue(sh.comandos.none { it.startsWith("mkdir") })
    }

    /** Se o cp não escreve mais nada (pen puxado), a cópia é abandonada em vez de esperar para sempre. */
    @Test fun copiaParadaEAbandonada() {
        val sh = ShellFalso(mapOf("$pen/Snes/A.sfc" to 1000L)); sh.congelado = true
        assertFalse(comShell(sh) { RetroLibraryTv.copiarComAcompanhantes(ctx, "$pen/Snes/A.sfc", "$dest/A.sfc") })
        assertTrue(sh.comandos.any { it.contains("&& kill") })
    }

    /** Arquivo citado pelo cue que não existe: nada é copiado. */
    @Test fun cueComArquivoFaltandoNaoCopiaNada() {
        val sh = ShellFalso(mapOf("$pen/PSX/Crash.cue" to 100L, "$pen/PSX/Crash (Track 1).bin" to 1000L))
        assertFalse(comShell(sh) { RetroLibraryTv.copiarComAcompanhantes(ctx, "$pen/PSX/Crash.cue", "$dest/Crash.cue") })
        assertTrue(sh.comandos.none { it.startsWith("mkdir") })
    }

    // ---------------------------------------------------------------- jogo de pasta da rede (baixa e entrega ao RetroArch)

    /** Conta falsa: `arquivos` (caminho na conta -> conteúdo); `quebraEm` = arquivo cuja leitura cai no meio. */
    private class ContaFalsa(val arquivos: Map<String, ByteArray>, val quebraEm: String? = null) : PastaArquivos {
        var lidos = 0
        override fun listar(caminho: String) = emptyList<PastaArquivos.Item>()
        override fun tamanho(caminho: String) = (arquivos[caminho]?.size ?: 0).toLong()
        override fun ler(caminho: String, posicao: Long): InputStream {
            lidos++
            val b = arquivos[caminho] ?: throw IOException("não existe")
            if (caminho == quebraEm) return object : InputStream() {
                var n = 0
                override fun read(): Int = if (n++ < 10) 1 else throw IOException("caiu")
            }
            return ByteArrayInputStream(b)
        }
        override fun close() {}
    }

    private fun conteudo(n: Int) = ByteArray(n) { (it % 251).toByte() }
    private fun volume(livre: Long = 10L shl 30, removivel: Boolean = true, raiz: String = pen): RetroLibraryTv.Volume {
        val dir = File(ctx.cacheDir, "volume-" + System.nanoTime()).apply { mkdirs() }
        return RetroLibraryTv.Volume(dir, raiz, removivel, livre)
    }
    private val destRede = "$pen/Android/data/com.retroarch/files/sofaly"

    @Test fun jogoDaRedeBaixaEEntregaPeloShellComProgresso() {
        val conta = ContaFalsa(mapOf("Roms/Snes/F-Zero.sfc" to conteudo(300_000)))
        val v = volume(); val sh = ShellFalso(emptyMap()); val vistos = mutableListOf<Int>()
        val saida = comShell(sh) { RetroLibraryTv.baixarParaEmulador(ctx, conta, "Roms/Snes/F-Zero.sfc", listOf(v), { vistos += it }) }
        assertEquals("$destRede/F-Zero.sfc", saida)
        assertEquals(listOf("$destRede/F-Zero.sfc"), sh.movidos)
        assertEquals(vistos.sorted(), vistos); assertEquals(100, vistos.last())
        assertTrue("o temporário do app é apagado no fim", !File(v.pasta, "rede-tmp").exists())
    }

    @Test fun cueDaRedeBaixaTambemOsArquivosQueCitaRelativosAPastaDele() {
        val conta = ContaFalsa(mapOf(
            "Roms/PSX/Crash.cue" to "FILE \"Crash (Track 1).bin\" BINARY\nFILE \"Crash (Track 2).bin\" BINARY\n".toByteArray(),
            "Roms/PSX/Crash (Track 1).bin" to conteudo(2000), "Roms/PSX/Crash (Track 2).bin" to conteudo(1000)))
        val sh = ShellFalso(emptyMap())
        val saida = comShell(sh) { RetroLibraryTv.baixarParaEmulador(ctx, conta, "Roms/PSX/Crash.cue", listOf(volume())) }
        assertEquals("$destRede/Crash.cue", saida)
        assertEquals(setOf("$destRede/Crash.cue", "$destRede/Crash (Track 1).bin", "$destRede/Crash (Track 2).bin"), sh.movidos.toSet())
    }

    @Test fun arquivoCitadoQueFaltaNaContaNaoBaixaNada() {
        val conta = ContaFalsa(mapOf("PSX/Crash.cue" to "FILE \"Faltando.bin\" BINARY\n".toByteArray()))
        val sh = ShellFalso(emptyMap())
        assertEquals(null, comShell(sh) { RetroLibraryTv.baixarParaEmulador(ctx, conta, "PSX/Crash.cue", listOf(volume())) })
        assertTrue(sh.movidos.isEmpty())
    }

    @Test fun cancelarNoMeioApagaOTemporarioENaoEntregaNada() {
        val conta = ContaFalsa(mapOf("Snes/A.sfc" to conteudo(500_000)))
        val v = volume(); val sh = ShellFalso(emptyMap()); var n = 0
        assertEquals(null, comShell(sh) { RetroLibraryTv.baixarParaEmulador(ctx, conta, "Snes/A.sfc", listOf(v), {}, { ++n > 2 }) })
        assertTrue(sh.movidos.isEmpty())
        assertTrue(!File(v.pasta, "rede-tmp").exists())
    }

    @Test fun conexaoQueCaiNoMeioFalhaSemEntregarJogoPelaMetade() {
        val conta = ContaFalsa(mapOf("Snes/A.sfc" to conteudo(500_000)), quebraEm = "Snes/A.sfc")
        val v = volume(); val sh = ShellFalso(emptyMap())
        assertEquals(null, comShell(sh) { RetroLibraryTv.baixarParaEmulador(ctx, conta, "Snes/A.sfc", listOf(v)) })
        assertTrue(sh.movidos.isEmpty()); assertTrue(!File(v.pasta, "rede-tmp").exists())
    }

    @Test fun shellQueNaoConfirmaAEntregaFalha() {
        val conta = ContaFalsa(mapOf("Snes/A.sfc" to conteudo(1000)))
        val v = volume(); val sh = ShellFalso(emptyMap()); sh.falhaMoverEm = "A.sfc"
        assertEquals(null, comShell(sh) { RetroLibraryTv.baixarParaEmulador(ctx, conta, "Snes/A.sfc", listOf(v)) })
        assertTrue(!File(v.pasta, "rede-tmp").exists())
    }

    @Test fun jogoJaEntregueAntesNaoBaixaDeNovo() {
        val conta = ContaFalsa(mapOf("Snes/A.sfc" to conteudo(1000)))
        val sh = ShellFalso(emptyMap()); sh.existentes = mapOf("$destRede/A.sfc" to 1000L)
        assertEquals("$destRede/A.sfc", comShell(sh) { RetroLibraryTv.baixarParaEmulador(ctx, conta, "Snes/A.sfc", listOf(volume())) })
        assertEquals(0, conta.lidos); assertTrue(sh.movidos.isEmpty())
    }

    @Test fun semEspacoNoVolumeNaoBaixaEPrefereOPenDriveQuandoCabe() {
        val conta = ContaFalsa(mapOf("Snes/A.sfc" to conteudo(1000)))
        val sh = ShellFalso(emptyMap())
        assertEquals(null, comShell(sh) { RetroLibraryTv.baixarParaEmulador(ctx, conta, "Snes/A.sfc", listOf(volume(livre = 1000))) })   // falta a folga
        assertEquals(0, conta.lidos)
        val interno = volume(removivel = false, raiz = "/storage/emulated/0")
        val saida = comShell(sh) { RetroLibraryTv.baixarParaEmulador(ctx, conta, "Snes/A.sfc", listOf(interno, volume())) }
        assertEquals("$destRede/A.sfc", saida)   // o pen, mesmo vindo depois na lista
    }
}
