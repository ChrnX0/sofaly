package br.paulo.tvlauncher

import br.paulo.tvlauncher.home.CruzLogica
import br.paulo.tvlauncher.home.SonsCruz
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Os sons da cruz são gerados em código: curtos, sem estourar e sem clique no começo nem no fim. */
class SonsCruzTest {
    @Test fun cadaSomEhCurtoLimpoEBaixo() {
        for (s in SonsCruz.Som.entries) {
            val a = SonsCruz.amostras(s)
            val ms = a.size * 1000 / 44100
            assertTrue("$s dura $ms ms", ms in 30..160)
            assertTrue("$s não estoura", a.all { it in -1f..1f })
            assertTrue("$s começa do silêncio", kotlin.math.abs(a[0]) < 0.01f)
            assertTrue("$s termina no silêncio", kotlin.math.abs(a.last()) < 0.01f)
            assertTrue("$s se ouve", a.maxOf { kotlin.math.abs(it) } > 0.2f)
        }
    }

    @Test fun pcmTemUmaAmostraPorValorECortaNosLimites() {
        val a = SonsCruz.amostras(SonsCruz.Som.ANDAR)
        assertEquals(a.size, SonsCruz.pcm16(a).size)
        val p = SonsCruz.pcm16(floatArrayOf(0f, 1f, -1f, 2f, -2f))
        assertEquals(listOf<Short>(0, 32767, -32767, 32767, -32767), p.toList())
    }

    /**
     * Sem SoundPool (08/12/2026): o load dele passa pelo MediaExtractor do sistema, que abortou o processo do launcher na
     * Sala (erro de CFI na libmedia, linha SoundDecoder_1). Os sons tocam como AudioTrack estático, numa linha própria.
     */
    @Test fun semSoundPoolENaLinhaPropria() {
        val fonte = br.paulo.tvlauncher.CodeSource.file("SonsCruz.kt").readText()
        val codigo = fonte.lines().filterNot { it.trimStart().startsWith("*") || it.trimStart().startsWith("//") }.joinToString("\n")
        assertTrue("SoundPool voltou", "SoundPool" !in codigo)
        assertTrue("MODE_STATIC", "AudioTrack.MODE_STATIC" in codigo)
        assertTrue("linha própria", "HandlerThread(\"sons-cruz\"" in codigo)
    }

    @Test fun cadaCategoriaTemSuaNotaNoGrupoEAbrir() {
        // os 5 mundos da linha (o Continuar virou item de cada mundo, 21/11/2026)
        val notas = (CruzLogica.Categoria.entries - CruzLogica.Categoria.CONTINUAR).map { SonsCruz.tom(SonsCruz.Som.GRUPO, it) }
        assertEquals("notas distintas", notas.size, notas.toSet().size)
        assertTrue("taxa entre metade e o dobro (0,5 a 2)", notas.all { it in 0.5f..2f })
        assertEquals(SonsCruz.tom(SonsCruz.Som.GRUPO, CruzLogica.Categoria.OUVIR), SonsCruz.tom(SonsCruz.Som.ABRIR, CruzLogica.Categoria.OUVIR))
        // andar e bater na borda não mudam de tom; sem categoria também não
        assertEquals(1f, SonsCruz.tom(SonsCruz.Som.ANDAR, CruzLogica.Categoria.JOGAR))
        assertEquals(1f, SonsCruz.tom(SonsCruz.Som.BORDA, CruzLogica.Categoria.JOGAR))
        assertEquals(1f, SonsCruz.tom(SonsCruz.Som.GRUPO, null))
    }

    @Test fun naNoiteDaCasaSaiMaisBaixo() {
        // noite padrão da casa (23h-7h): o mesmo relógio do Não perturbe e do filtro
        val ini = br.paulo.tvlauncher.alarm.NoiteCasa.PADRAO_INICIO
        val fim = br.paulo.tvlauncher.alarm.NoiteCasa.PADRAO_FIM
        val dia = SonsCruz.volume(15 * 60, ini, fim)
        for (h in listOf(23, 0, 3, 6)) assertTrue("$h h", SonsCruz.volume(h * 60, ini, fim) < dia)
        for (h in listOf(7, 12, 22)) assertEquals("$h h", dia, SonsCruz.volume(h * 60, ini, fim))
        // a casa que dorme às 21h30: os sons baixam junto
        assertTrue(SonsCruz.volume(21 * 60 + 30, 21 * 60 + 30, 6 * 60) < dia)
        assertEquals(dia, SonsCruz.volume(21 * 60 + 29, 21 * 60 + 30, 6 * 60))
    }
}
