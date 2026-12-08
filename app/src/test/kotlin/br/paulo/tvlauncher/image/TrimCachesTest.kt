package br.paulo.tvlauncher.image

import br.paulo.tvlauncher.CodeSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Caches de imagem soltos quando falta memória (refatoração G, etapa 5, 02/12/2026). O Android não deixa montar um
 * bitmap no teste do computador, então o teste lê o código: a liberação está no mesmo bloco (mesmos níveis,
 * Memoria.soltarCaches, MemoriaTest) que IconSetArt.soltar(), e nenhuma delas dá recycle() (um bitmap que uma tela ainda
 * desenha não pode ser reciclado; soltar só esquece a referência e o cache se refaz no próximo uso).
 */
class TrimCachesTest {
    private val soltos = listOf("GlassBackground.soltar()", "FundoEscuroPronto.soltar()", "PerfilAvatar.soltar()", "IconSetArt.soltar()")

    /** O corpo de `if (Memoria.soltarCaches(level)) { ... }` no LauncherApp.onTrimMemory. */
    private fun blocoDoTrim(): String {
        val s = CodeSource.file("LauncherApp.kt").readText()
        val ini = s.indexOf("if (Memoria.soltarCaches(level)) {")
        assertTrue("LauncherApp.onTrimMemory mudou: ache o bloco que solta os caches", ini >= 0)
        var nivel = 0
        for (i in s.indexOf('{', ini) until s.length) {
            when (s[i]) { '{' -> nivel++; '}' -> if (--nivel == 0) return s.substring(ini, i) }
        }
        error("bloco sem fim")
    }

    @Test fun soltaNosMesmosNiveisQueOsOutrosCaches() {
        val bloco = blocoDoTrim()
        for (c in soltos) assertTrue("$c fora do bloco de Memoria.soltarCaches", c in bloco)
        // Os fundos só com nenhuma tela nossa aberta (Memoria.soltarFundos): com uma aberta, soltar refaria tudo em dobro.
        val ini = bloco.indexOf("if (Memoria.soltarFundos(level, telasAbertas)) {")
        assertTrue("os fundos perderam o portão Memoria.soltarFundos", ini >= 0)
        var nivel = 0; var fim = -1
        for (i in bloco.indexOf('{', ini) until bloco.length) { when (bloco[i]) { '{' -> nivel++; '}' -> if (--nivel == 0) { fim = i; break } } }
        val fundos = bloco.substring(ini, fim)
        for (c in listOf("GlassBackground.soltar()", "FundoEscuroPronto.soltar()")) assertTrue("$c fora do portão dos fundos", c in fundos)
        for (c in listOf("PerfilAvatar.soltar()", "IconSetArt.soltar()")) assertFalse("$c não depende de tela aberta", c in fundos)
    }

    /** O corpo da função `soltar()` do objeto [objeto] em [arquivo] (uma linha com `=` ou um bloco). */
    private fun corpoSoltar(arquivo: String, objeto: String): String {
        val s = CodeSource.file(arquivo).readText()
        val obj = s.indexOf("object $objeto")
        assertTrue("object $objeto não achado em $arquivo", obj >= 0)
        val f = s.indexOf("fun soltar()", obj)
        assertTrue("$objeto.soltar() não achado", f >= 0)
        val resto = s.substring(f)
        val fim = if (resto.substringBefore('\n').contains("=")) resto.indexOf('\n') else {
            var nivel = 0; var fim = -1
            for (i in resto.indexOf('{') until resto.length) { when (resto[i]) { '{' -> nivel++; '}' -> if (--nivel == 0) { fim = i; break } } }
            fim
        }
        return resto.substring(0, fim)
    }

    @Test fun soltarSoEsqueceAReferenciaNuncaRecicla() {
        val corpos = mapOf(
            "GlassBackground" to corpoSoltar("StripBackground.kt", "GlassBackground"),
            "FundoEscuroPronto" to corpoSoltar("Fundos.kt", "FundoEscuroPronto"),
            "PerfilAvatar" to corpoSoltar("PerfilAvatar.kt", "PerfilAvatar"),
        )
        for ((nome, corpo) in corpos) {
            assertFalse("$nome.soltar() recicla: uma tela aberta ainda pode desenhar o bitmap", "recycle" in corpo)
            assertTrue("$nome.soltar() não limpa o mapa", ".clear()" in corpo)
        }
        // GlassBackground guarda dois mapas, cada um sob a própria trava (as mesmas de of() e nitida()).
        val vidro = corpos.getValue("GlassBackground")
        assertTrue(vidro, "synchronized(cache) { cache.clear() }" in vidro && "synchronized(nitidas) { nitidas.clear() }" in vidro)
    }

    @Test fun mapasDaHomeNaReguaSemPrenderATela() {
        val s = CodeSource.file("HomeCreate.kt").readText()   // régua e onCreate moram em HomeCreate desde 08/12/2026
        val regs = Regex("""ImageLedger\.registerCache\("MainActivity\.(\w+)", this\) \{ a -> ImageLedger\.sizeOf\(a\.([\w.]+)\.values\) \}""")
            .findAll(s).map { it.groupValues[1] to it.groupValues[2] }.toList()
        // A medida usa só o parâmetro (a.mapa): sem capturar a Activity, a referência fraca do livro vale.
        assertEquals(listOf("capas", "iconeCruzApp", "bannersTodos", "arteAtalho", "imagensPlugin"), regs.map { it.first })
        // Capas, arte e ícones da cruz moram em HomeCoverState / HomeCrossIconCache desde 07/12/2026, e as imagens dos
        // plugins em HomeOutsideCards desde 08/12/2026; o nome no livro ficou o mesmo.
        val ondeMora = mapOf("capas" to "capasDaHome.porPacote", "iconeCruzApp" to "iconesDaCruz.bitmapApp", "arteAtalho" to "capasDaHome.arteAtalho",
            "imagensPlugin" to "deFora.imagensPlugin")
        for ((nome, mapa) in regs) assertEquals(ondeMora[nome] ?: nome, mapa)
        assertTrue("mapasNaRegua() não é chamada no onCreate (montarHome)", Regex("""\n\s+mapasNaRegua\(\)\n""").containsMatchIn(s))
    }
}
