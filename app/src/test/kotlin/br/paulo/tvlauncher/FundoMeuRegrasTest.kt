package br.paulo.tvlauncher

import br.paulo.tvlauncher.home.FundoMeuRegras
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FundoMeuRegrasTest {
    @Test fun tipoPeloNome() {
        assertEquals(FundoMeuRegras.Tipo.IMAGEM, FundoMeuRegras.tipo("praia.JPG"))
        assertEquals(FundoMeuRegras.Tipo.ANIMADA, FundoMeuRegras.tipo("gato.gif"))
        assertEquals(FundoMeuRegras.Tipo.VIDEO, FundoMeuRegras.tipo("lareira.mp4"))
        assertNull(FundoMeuRegras.tipo("nota.txt"))
        assertNull(FundoMeuRegras.tipo("semextensao"))
    }

    @Test fun semAjusteSemFiltro() = assertNull(FundoMeuRegras.matriz(0, 0))

    @Test fun matrizDeBrilhoEContraste() {
        // Contraste +20: escala 1,2 em volta de 128 (soma 128*(1-1,2) = -25,6). Brilho +20: soma 51.
        val m = FundoMeuRegras.matriz(20, 20)!!
        assertEquals(1.2f, m[0], 1e-4f); assertEquals(1.2f, m[6], 1e-4f); assertEquals(1.2f, m[12], 1e-4f)
        assertEquals(-25.6f + 51f, m[4], 1e-3f)
        assertEquals(1f, m[18], 0f)   // alfa intacto
        // Só brilho -40: escala 1, soma -102.
        assertArrayEquals(floatArrayOf(1f, 0f, 0f, 0f, -102f), FundoMeuRegras.matriz(-40, 0)!!.copyOfRange(0, 5), 1e-3f)
    }

    @Test fun degrausDaoAVolta() {
        var v = 0
        val vistos = mutableListOf<Int>()
        repeat(5) { v = FundoMeuRegras.proximoDegrau(v); vistos += v }
        assertEquals(listOf(20, 40, -40, -20, 0), vistos)
        assertEquals(20, FundoMeuRegras.proximoDegrau(77))   // valor estranho guardado: recomeça
    }

    @Test fun amostragemNaoPassaDaTela() {
        assertEquals(2, FundoMeuRegras.amostragem(4000, 3000, 1920, 1080))
        assertEquals(1, FundoMeuRegras.amostragem(1920, 1080, 1920, 1080))
        assertEquals(4, FundoMeuRegras.amostragem(8000, 6000, 1920, 1080))
    }

    @Test fun alvoNaoPassaDe1080p() {
        assertEquals(1920, FundoMeuRegras.alvo(3840)); assertEquals(1080, FundoMeuRegras.alvoAlt(2160))
        assertEquals(1280, FundoMeuRegras.alvo(1280)); assertEquals(720, FundoMeuRegras.alvoAlt(720))
        assertEquals(1, FundoMeuRegras.alvo(0))
    }

    /** A foto 2560x1440 da Sala (14,1 MB): a metade dela não cobre 1920x1080, então a amostragem sozinha deixava inteira. */
    @Test fun fotoDe1440pEncolheParaATela() {
        val s = FundoMeuRegras.amostragem(2560, 1440, FundoMeuRegras.alvo(1920), FundoMeuRegras.alvoAlt(1080))
        assertEquals(1, s)
        val escala = br.paulo.tvlauncher.image.SampleSize.exactScale(2560, 1440, 1920, 1080, br.paulo.tvlauncher.image.SampleSize.Mode.BOTH_SIDES_HALF, s)
        assertEquals(2560 to 1920, escala)   // (de, para): a largura 2560 vira 1920 (14,7 MB -> 8,3 MB)
        // 1920x1080 de origem não encolhe nada.
        assertNull(br.paulo.tvlauncher.image.SampleSize.exactScale(1920, 1080, 1920, 1080, br.paulo.tvlauncher.image.SampleSize.Mode.BOTH_SIDES_HALF, 1))
    }

    /** Vídeo do descanso nunca toca som: volume 0 E faixa de áudio desligada (o teste de áudio real é na TV, pela Revisão). */
    @Test fun videoDoDescansoFicaMudo() {
        val src = CodeSource.file("VideoLayer.kt").readText()
        assertTrue(src.contains("volume = 0f"))
        assertTrue(src.contains("setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)"))
    }

    private fun arq(vararg n: String) = n.map { java.io.File(it) }

    /** O vídeo que a pessoa mandou tem de passar cedo: o primeiro item é vídeo e depois vem um a cada 3 (Sala 02/12/2026: nunca apareceu). */
    @Test fun videoEntraCedoNoPalco() {
        val fotos = arq(*Array(40) { "f$it.jpg" })
        val ordem = FundoMeuRegras.ordemDoPalco(fotos, arq("meu.mp4"), java.util.Random(7))
        assertEquals("meu.mp4", ordem[0].name)
        assertEquals(41, ordem.size)
        assertEquals(fotos.map { it.name }.toSet(), ordem.drop(1).map { it.name }.toSet())   // nenhuma foto some nem repete
    }

    @Test fun variosVideosFicamEspalhados() {
        val ordem = FundoMeuRegras.ordemDoPalco(arq(*Array(9) { "f$it.jpg" }), arq("a.mp4", "b.mp4", "c.mp4"), java.util.Random(1))
        assertEquals(listOf(0, 3, 6), ordem.withIndex().filter { it.value.name.endsWith(".mp4") }.map { it.index })
        assertEquals(12, ordem.size)
    }

    @Test fun semVideoOuSemFotoNadaQuebra() {
        assertEquals(5, FundoMeuRegras.ordemDoPalco(arq(*Array(5) { "f$it.jpg" }), emptyList()).size)
        assertEquals(listOf("a.mp4", "b.mp4"), FundoMeuRegras.ordemDoPalco(emptyList(), arq("a.mp4", "b.mp4"), java.util.Random(3)).map { it.name }.sorted())
        assertTrue(FundoMeuRegras.ordemDoPalco(emptyList(), emptyList()).isEmpty())
    }

    /** A foto do descanso segue em 1920x1080 (nitidez) e nunca há duas na memória: a de antes é solta ANTES de decodificar a próxima. */
    @Test fun umaFotoPorVezNoDescanso() {
        assertEquals(1920, FundoMeuRegras.alvo(3840))
        assertEquals(1080, FundoMeuRegras.alvoAlt(2160))
        val src = CodeSource.file("SleepingHome.kt").readText()
        val sai = src.indexOf("p.removeView(sai); (sai as? br.paulo.tvlauncher.home.FundoVivo)?.soltar()")
        val entra = src.indexOf("entrarMidia(p)", sai)
        assertTrue("solta a anterior e só depois entra a próxima", sai > 0 && entra > sai)
        assertTrue("sem esmaecer cruzado: o item que sai some antes", !src.contains("p.addView(entra, FrameLayout.LayoutParams(-1, -1))\n            // Vídeo (SurfaceView) não esmaece por alpha do pai: entra inteiro e o próprio VideoLayer clareia do preto.\n            if (entra.temVideo) entra.alpha = 1f else entra.animate().alpha(1f).setDuration(2000)"))
    }
}
