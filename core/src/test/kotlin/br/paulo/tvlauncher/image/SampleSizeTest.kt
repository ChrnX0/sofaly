package br.paulo.tvlauncher.image

import br.paulo.tvlauncher.image.SampleSize.Mode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [SampleSize] tem de dar o MESMO fator que cada laço escrito à mão dava (02/12/2026). Os laços antigos estão copiados
 * abaixo, como estavam em cada arquivo, e são comparados numa grade de tamanhos (inclusive -1 e 0, o tamanho de uma
 * imagem que não abriu) com vários alvos por modo.
 */
class SampleSizeTest {
    // ------------------------------------------------------------ os laços antigos, copiados

    /** PluginsTv.imagem (lado 256). */
    private fun pluginsTv(ow: Int, oh: Int): Int {
        var amostra = 1
        while (maxOf(ow, oh) / (amostra * 2) >= 256) amostra *= 2
        return amostra
    }

    /** MidiaRedeActivity.baixarCapa (pôster 400x600). */
    private fun midiaCapa(ow: Int, oh: Int): Int {
        var amostra = 1
        while (ow / (amostra * 2) >= 400 && oh / (amostra * 2) >= 600) amostra *= 2
        return amostra
    }

    /** MidiaRedeActivity.reduzir (foto, 1920x1080). */
    private fun midiaFoto(ow: Int, oh: Int): Int {
        var amostra = 1
        while (ow / (amostra * 2) >= 1920 || oh / (amostra * 2) >= 1080) amostra *= 2
        return amostra
    }

    /** AppChannels.pedirCapa. */
    private fun appChannels(ow: Int, larguraPx: Int): Int {
        var amostra = 1
        while (ow / (amostra * 2) >= larguraPx) amostra *= 2
        return amostra
    }

    /** Fundos.baixar. */
    private fun fundos(ow: Int): Int {
        var amostra = 1
        while (ow / (amostra * 2) >= 1920) amostra *= 2
        return amostra
    }

    /** PerfilAvatar.carregarFoto. */
    private fun perfilAvatar(ow: Int, oh: Int, lado: Int): Int {
        var amostra = 1
        while (ow / (amostra * 2) >= lado * 2 && oh / (amostra * 2) >= lado * 2) {
            amostra *= 2
        }
        return amostra
    }

    /** PlayerLogos.decodificar. */
    private fun playerLogos(ow: Int, oh: Int, lado: Int): Int {
        var amostra = 1
        while (maxOf(ow, oh) / (amostra * 2) >= lado) amostra *= 2
        return amostra
    }

    /** FundoMeuRegras.amostragem. */
    private fun amostragem(w: Int, h: Int, alvoW: Int, alvoH: Int): Int {
        var s = 1
        while (w / (s * 2) >= alvoW && h / (s * 2) >= alvoH) s *= 2
        return s
    }

    /** FotosProtetor.reducao. */
    private fun reducao(larguraFoto: Int, alturaFoto: Int, largura: Int, altura: Int): Int {
        var n = 1
        while (larguraFoto / (n * 2) >= largura && alturaFoto / (n * 2) >= altura) n *= 2
        return n
    }

    /** RecadoImagem.amostra. */
    private fun recadoAmostra(largura: Int, altura: Int, maxLado: Int): Int {
        var a = 1
        while (maxOf(largura, altura) / a > maxLado) a *= 2
        return a
    }

    /** FotoPerfil.amostra (MAIOR_LADO_DECODIFICADO = 4096). */
    private fun fotoPerfilAmostra(largura: Int, altura: Int, alvo: Int): Int {
        var a = 1
        while (minOf(largura, altura) / (a * 2) >= alvo * 2) a *= 2
        while (maxOf(largura, altura) / a > 4096) a *= 2
        return a
    }

    // ------------------------------------------------------------ a grade

    private val larguras = listOf(-1, 0) + (1..8000 step 37)
    private val alturas = listOf(-1, 0) + (1..8000 step 41)
    /** Também as bordas exatas (potência de 2 vezes o alvo, e um a menos), onde ">=" e ">" se separam. */
    private val bordas = listOf(255, 256, 511, 512, 513, 1023, 1024, 1199, 1200, 1201, 1919, 1920, 2159, 2160, 2399, 2400, 3839, 3840,
        4095, 4096, 4097, 4319, 4320, 4799, 4800, 6400, 8191, 8192, 9600, 12000)
    private val ws = (larguras + bordas).distinct()
    private val hs = (alturas + bordas).distinct()

    private fun grade(nome: String, velho: (Int, Int) -> Int, novo: (Int, Int) -> Int) {
        var n = 0
        for (w in ws) for (h in hs) {
            assertEquals("$nome em ${w}x$h", velho(w, h), novo(w, h)); n++
        }
        assertTrue(n > 40_000)
    }

    @Test fun pluginsTv() = grade("PluginsTv", ::pluginsTv) { w, h -> SampleSize.of(w, h, 256, Mode.ANY_SIDE_HALF) }

    @Test fun midiaRedeCapa() = grade("MidiaRede capa", ::midiaCapa) { w, h -> SampleSize.of(w, h, 400, 600, Mode.BOTH_SIDES_HALF) }

    @Test fun midiaRedeFoto() = grade("MidiaRede foto", ::midiaFoto) { w, h -> SampleSize.of(w, h, 1920, 1080, Mode.ANY_SIDE_HALF) }

    @Test fun appChannels() {
        for (alvo in listOf(1, 240, 360, 480, 720)) grade("AppChannels $alvo", { w, _ -> appChannels(w, alvo) }) { w, h ->
            SampleSize.of(w, h, alvo, Mode.WIDTH_HALF)
        }
    }

    @Test fun fundos() = grade("Fundos", { w, _ -> fundos(w) }) { w, h -> SampleSize.of(w, h, 1920, Mode.WIDTH_HALF) }

    @Test fun perfilAvatar() {
        for (lado in listOf(1, 48, 96, 144, 200)) grade("PerfilAvatar $lado", { w, h -> perfilAvatar(w, h, lado) }) { w, h ->
            SampleSize.of(w, h, lado * 2, Mode.BOTH_SIDES_HALF)
        }
    }

    @Test fun playerLogos() {
        for (lado in listOf(1, 64, 216, 360, 540)) grade("PlayerLogos $lado", { w, h -> playerLogos(w, h, lado) }) { w, h ->
            SampleSize.of(w, h, lado, Mode.ANY_SIDE_HALF)
        }
    }

    @Test fun fundoMeuAmostragem() {
        for ((aw, ah) in listOf(1920 to 1080, 1280 to 720, 3840 to 2160, 960 to 540, 1 to 1)) {
            grade("FundoMeuRegras ${aw}x$ah", { w, h -> amostragem(w, h, aw, ah) }) { w, h -> SampleSize.of(w, h, aw, ah, Mode.BOTH_SIDES_HALF) }
        }
    }

    @Test fun fotosProtetorReducao() {
        for ((aw, ah) in listOf(1920 to 1080, 1280 to 720, 1080 to 1920, 3840 to 2160)) {
            grade("FotosProtetor ${aw}x$ah", { w, h -> reducao(w, h, aw, ah) }) { w, h -> SampleSize.of(w, h, aw, ah, Mode.BOTH_SIDES_HALF) }
        }
    }

    @Test fun recadoImagemAmostra() {
        for (maxLado in listOf(0, 1, 512, 960, 1920)) grade("RecadoImagem $maxLado", { w, h -> recadoAmostra(w, h, maxLado) }) { w, h ->
            SampleSize.of(w, h, maxLado, Mode.LONG_SIDE_AT_MOST)
        }
    }

    @Test fun fotoPerfilAmostra() {
        for (alvo in listOf(1, 128, 256, 512)) grade("FotoPerfil $alvo", { w, h -> fotoPerfilAmostra(w, h, alvo) }) { w, h ->
            SampleSize.of(w, h, alvo * 2, Mode.BOTH_SIDES_HALF, maxLongSide = 4096)
        }
    }

    // ------------------------------------------------------------ o ajuste exato

    /**
     * O que o BitmapFactory faz com inDensity/inTargetDensity: lado amostrado * alvo/densidade, arredondado. O lado
     * amostrado é a divisão para baixo (PNG, WebP) ou para cima (JPEG), conforme o formato: [paraCima].
     */
    private fun escalado(lado: Int, amostra: Int, par: Pair<Int, Int>, paraCima: Boolean = false): Int {
        val amostrado = if (paraCima) (lado + amostra - 1) / amostra else lado / amostra
        return (amostrado * (par.second.toFloat() / par.first) + 0.5f).toInt()
    }

    @Test fun exatoCobreOAlvoDoPoster() {
        val a = SampleSize.of(1000, 1500, 400, 600, Mode.BOTH_SIDES_HALF)   // 2: 500x750
        val par = SampleSize.exactScale(1000, 1500, 400, 600, Mode.BOTH_SIDES_HALF, a)!!
        assertEquals(400, escalado(1000, a, par)); assertEquals(600, escalado(1500, a, par))
        // Mais largo que 2:3: a altura manda (cobre), a largura sobra.
        val a2 = SampleSize.of(2000, 1500, 400, 600, Mode.BOTH_SIDES_HALF)
        val p2 = SampleSize.exactScale(2000, 1500, 400, 600, Mode.BOTH_SIDES_HALF, a2)!!
        assertEquals(600, escalado(1500, a2, p2)); assertTrue(escalado(2000, a2, p2) >= 400)
        // O caso da revisão: 1603x2405 com amostra 4 (400x601); o par antigo (sobre o original) dava 399. Agora nem
        // encolhe (passa do alvo em menos de 10%), e um caso que encolhe sai exato.
        assertNull(SampleSize.exactScale(1603, 2405, 400, 600, Mode.BOTH_SIDES_HALF, SampleSize.of(1603, 2405, 400, 600, Mode.BOTH_SIDES_HALF)))
        val a3 = SampleSize.of(1599, 2399, 400, 600, Mode.BOTH_SIDES_HALF)   // 2: 799x1199
        val p3 = SampleSize.exactScale(1599, 2399, 400, 600, Mode.BOTH_SIDES_HALF, a3)!!
        assertEquals(400, escalado(1599, a3, p3)); assertTrue(escalado(2399, a3, p3) >= 600)
        assertTrue(escalado(1599, a3, p3, paraCima = true) in 400..401); assertTrue(escalado(2399, a3, p3, paraCima = true) >= 600)
    }

    @Test fun exatoNoLadoMaiorENaLargura() {
        val a = SampleSize.of(900, 600, 256, Mode.ANY_SIDE_HALF)   // 2: 450x300
        val par = SampleSize.exactScale(900, 600, 256, 256, Mode.ANY_SIDE_HALF, a)!!
        assertEquals(256, escalado(900, a, par))
        val b = SampleSize.of(1280, 720, 480, Mode.WIDTH_HALF)   // 2: 640x360
        val pb = SampleSize.exactScale(1280, 720, 480, 480, Mode.WIDTH_HALF, b)!!
        assertEquals(480, escalado(1280, b, pb))
        // 1000 -> 500 é só 4% acima de 480: não vale um segundo bitmap.
        assertNull(SampleSize.exactScale(1000, 562, 480, 480, Mode.WIDTH_HALF, SampleSize.of(1000, 562, 480, Mode.WIDTH_HALF)))
    }

    @Test fun exatoNuncaAmplia() {
        assertNull(SampleSize.exactScale(400, 600, 400, 600, Mode.BOTH_SIDES_HALF, 1))
        assertNull(SampleSize.exactScale(200, 300, 400, 600, Mode.BOTH_SIDES_HALF, 1))
        assertNull(SampleSize.exactScale(-1, -1, 400, 600, Mode.BOTH_SIDES_HALF, 1))
        assertNull(SampleSize.exactScale(4000, 3000, 960, 960, Mode.LONG_SIDE_AT_MOST, 4))
    }

    /**
     * Em toda a grade e nos dois arredondamentos do decodificador: o lado que manda sai no alvo (para baixo: exato; para
     * cima: alvo ou alvo+1), o outro nunca abaixo do alvo (BOTH cobre), e nada passa do tamanho amostrado.
     */
    @Test fun exatoNaGrade() {
        var encolheu = 0
        for (w in ws) for (h in hs) {
            if (w <= 0 || h <= 0) continue
            val a = SampleSize.of(w, h, 400, 600, Mode.BOTH_SIDES_HALF)
            val par = SampleSize.exactScale(w, h, 400, 600, Mode.BOTH_SIDES_HALF, a) ?: continue
            encolheu++
            for (cima in listOf(false, true)) {
                val ew = escalado(w, a, par, cima); val eh = escalado(h, a, par, cima)
                val sw = if (cima) (w + a - 1) / a else w / a; val sh = if (cima) (h + a - 1) / a else h / a
                val msg = "${w}x$h amostra $a cima=$cima -> ${ew}x$eh"
                assertTrue(msg, ew <= sw && eh <= sh)
                assertTrue(msg, ew >= 400 && eh >= 600)
                val folga = if (cima) 1 else 0
                assertTrue(msg, ew <= 400 + folga || eh <= 600 + folga)
            }
        }
        assertTrue("a grade tem de exercitar o ajuste ($encolheu)", encolheu > 1000)
    }
}
