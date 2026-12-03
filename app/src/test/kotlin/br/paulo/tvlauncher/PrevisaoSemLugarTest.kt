package br.paulo.tvlauncher

import br.paulo.tvlauncher.weather.LocalClima
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Previsão sem lugar (Revisão na Sala, build da Play nova, 03/12/2026): a tela dizia "Confira a internet" com a rede boa.
 * Agora pede a cidade num campo só; 8 dígitos viram CEP, o resto é nome de cidade.
 */
class PrevisaoSemLugarTest {
    @Test fun cepSoComOitoDigitos() {
        assertTrue(LocalClima.ehCep("01001000"))
        assertTrue(LocalClima.ehCep("01001-000"))
        assertTrue(LocalClima.ehCep(" 01.001-000 "))
        assertFalse(LocalClima.ehCep("0100100"))
        assertFalse(LocalClima.ehCep("010010001"))
        assertFalse(LocalClima.ehCep("São Paulo"))
        assertFalse(LocalClima.ehCep("10115 Berlin"))
        assertFalse(LocalClima.ehCep(""))
    }

    @Test fun telaUsaOMotivoCertoEOferecePedirCidade() {
        val tela = CodeSource.file("PrevisaoActivity.kt").readText()
        assertTrue("o erro olha se faltou o lugar", "Forecast.semLugar" in tela)
        assertTrue("sem lugar, o botão pede a cidade", "pedirCidade()" in tela && "R.string.pv_escolher_cidade" in tela)
        val previsao = CodeSource.file("Forecast.kt").readText()
        assertTrue("load marca semLugar antes de devolver null", "semLugar = ponto == null" in previsao)
    }
}
