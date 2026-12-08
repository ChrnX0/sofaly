package br.paulo.tvlauncher

import br.paulo.tvlauncher.home.IconeCruz.Estilo as E
import br.paulo.tvlauncher.home.StripHome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Controles da HOME que não faziam nada na barra única (varredura de 03/12/2026): o que a pele do vidro escuro decide
 * (ícones em traço, vão e cantos das Fileiras) não aparece como opção; o que sobrou da cruz (ícone do mundo, ritmo)
 * sai; "Ícones dos apps" Redondo/Só o símbolo vale também onde o app tem banner de TV.
 */
class HomeDeadControlsTest {
    private val padrao = StripHome.DEFAULT

    // ---- 0: "Ícones da tela inicial" e "Trocar ícone" só onde a pele não força o traço (espelha o `tema` do StripLayer)
    @Test fun estiloDoIconeSoValeForaDaPele() {
        assertFalse("padrão: vidro escuro colorido = traço do tema", padrao.iconStyleApplies)
        assertFalse(padrao.copy(mood = StripHome.Mood.GLOW).iconStyleApplies)
        assertFalse("a pele dos ícones vale em todo formato com placa", padrao.copy(format = StripHome.Format.CLASSIC).iconStyleApplies)
        assertFalse("azulejo: o card nosso é sempre a peça das Configurações", padrao.copy(mood = StripHome.Mood.TILE).iconStyleApplies)
        assertFalse("Serra (branco + azulejo)", padrao.copy(own = StripHome.Own.WHITE, mood = StripHome.Mood.TILE).iconStyleApplies)
        assertTrue(padrao.copy(own = StripHome.Own.WHITE).iconStyleApplies)
        assertTrue(padrao.copy(own = StripHome.Own.GLASS).iconStyleApplies)
        assertTrue("logo solto: sem placa, o ícone do item como é", padrao.copy(format = StripHome.Format.LOGO).iconStyleApplies)
        assertTrue("logo solto vale até no azulejo", padrao.copy(format = StripHome.Format.LOGO, mood = StripHome.Mood.TILE).iconStyleApplies)
    }

    // ---- 0b: no branco e no vidro o Símbolo vira a Linha (StripLayer.iconeProprio): no "Trocar ícone" não aparece repetido
    @Test fun simboloRepetidoSaiDoTrocarIcone() {
        val branco = padrao.copy(own = StripHome.Own.WHITE)
        assertTrue(branco.symbolLooksLikeLine)
        assertTrue(padrao.copy(own = StripHome.Own.GLASS).symbolLooksLikeLine)
        assertFalse("logo solto: o Símbolo é ele mesmo", branco.copy(format = StripHome.Format.LOGO).symbolLooksLikeLine)
        assertFalse(StripHome.iconChoices(branco, null).contains(E.SIMBOLO))
        assertEquals(E.entries.size - 1, StripHome.iconChoices(branco, null).size)
        assertTrue("o escolhido continua marcado", StripHome.iconChoices(branco, E.SIMBOLO).contains(E.SIMBOLO))
        assertEquals(E.entries.toList(), StripHome.iconChoices(branco.copy(format = StripHome.Format.LOGO), null))
        val icones = CodeSource.file("HomeCrossIcons.kt").readText()
        assertTrue("o Trocar ícone lista as escolhas do mundo", icones.contains("StripHome.iconChoices(opcoes, atual)"))
    }

    @Test fun algumMundoComOutroJeitoTrazAOpcaoDeVolta() {
        val logo = StripHome.Format.LOGO.ordinal
        assertFalse(StripHome.appliesInAnyWorld(padrao, listOf(null, null)) { it.iconStyleApplies })
        assertTrue("um mundo de logo solto usa o estilo", StripHome.appliesInAnyWorld(padrao, listOf(null, logo)) { it.iconStyleApplies })
        assertFalse("sem mundos: o geral decide", StripHome.appliesInAnyWorld(padrao, emptyList()) { it.iconStyleApplies })
    }

    @Test fun telasMostramAsOpcoesDeIconeSoQuandoValem() {
        val cfg = CodeSource.file("ConfigAppearanceTab.kt").readText()
        assertTrue("a linha 'Ícones da tela inicial' depende da pele", Regex("""if \(StripHome\.iconStyleApplies\(this\)\)\s*c\.addView\(linhaIcones""").containsMatchIn(cfg))
        val menu = CodeSource.file("HomeCrossTools.kt").readText()
        assertTrue("'Trocar ícone' do item depende das opções do mundo dele", menu.contains(".iconStyleApplies"))
    }

    // ---- 1: o ícone do mundo não é desenhado pela barra (WorldMotion/WorldGlyph): a opção e a escolha da categoria saem
    @Test fun semIconeDoMundo() {
        assertFalse(CodeSource.file("HomeWorldMenu.kt").readText().contains("wo_icone_mundo"))
        val icones = CodeSource.file("HomeCrossIcons.kt").readText()
        assertFalse("sem 'a categoria dele' no Trocar ícone", icones.contains("cruz_icone_categoria"))
        assertTrue(Regex("""fun MainActivity\.trocarIconeSofaly\(tipo: IconeCruz\.Tipo, nome: String, opcoes: StripHome\.Options\)""").containsMatchIn(icones))
    }

    // ---- 2: Redondo / Só o símbolo valem também nos formatos com banner
    @Test fun bannerSoNoEstiloBanner() {
        val src = CodeSource.file("HomeCrossIcons.kt").readText()
        val corpo = src.substringAfter("fun MainActivity.bannerDaFaixa(").substringAfter("{").trimStart()
        assertTrue("a 1ª coisa do bannerDaFaixa é conferir o estilo: ${corpo.take(120)}",
            corpo.startsWith("if (iconesDaCruz.estiloApp != LayoutHome.IconeAppCruz.BANNER) return pronto(null)"))
    }

    // ---- 3: "Espaçamento da tela inicial" mexia só no ritmo da cruz que saiu (e nas telas de Ouvir): sai do Ajuste fino
    @Test fun semRitmoDaCruzNoAjusteFino() {
        assertFalse(CodeSource.file("FineTuneActivity.kt").readText().contains("ac_ritmo"))
        assertFalse("o ritmo não refaz a HOME", CodeSource.file("HomeRecreate.kt").readText()
            .substringAfter("fun MainActivity.assinaturaDoLayout()").substringBefore("fun MainActivity.recriar").contains("CrossRhythm"))
    }

    // ---- 4: na pele, o vão e os cantos são os das Fileiras (8 dp, escolha do Paulo): as linhas somem
    @Test fun vaoECantosSoForaDaPele() {
        assertFalse(padrao.gapApplies)
        assertFalse(padrao.cornersApply)
        assertTrue("a placa de vidro usa os cantos escolhidos", padrao.copy(glass = true).cornersApply)
        assertFalse("a placa de vidro não muda o vão da pele", padrao.copy(glass = true).gapApplies)
        val branco = padrao.copy(own = StripHome.Own.WHITE)
        assertTrue(branco.gapApplies); assertTrue(branco.cornersApply)
        assertFalse("redondo é sempre círculo", branco.copy(format = StripHome.Format.ROUND).cornersApply)
        assertTrue(branco.copy(format = StripHome.Format.ROUND).gapApplies)
        assertEquals("a pele continua com 8 dp", 8f to 8f, padrao.vao to padrao.raio)
        val src = CodeSource.file("FineTuneActivity.kt").readText()
        assertTrue(Regex("""R\.string\.st_espaco,[^\n]*mostra = \{ aplica \{ it\.gapApplies \} \}""").containsMatchIn(src))
        assertTrue(Regex("""R\.string\.st_cantos,[^\n]*mostra = \{ aplica \{ it\.cornersApply \} \}""").containsMatchIn(src))
    }
}
