package br.paulo.tvlauncher.settings

import org.junit.Assert.assertEquals
import org.junit.Test

/** Rótulo das chaves de Extras dividido em título + explicação (teste 100%, 23/11/2026). */
class ExtrasPartesTest {
    @Test fun doisPontos() = assertEquals("Pular abertura (IntroDB)" to "Nos episódios, a TV pergunta",
        Extras.titleAndDetail("Pular abertura (IntroDB): nos episódios, a TV pergunta"))

    @Test fun parentesesNoFim() = assertEquals("Atualização do sistema só de madrugada" to "3h às 5h",
        Extras.titleAndDetail("Atualização do sistema só de madrugada (3h às 5h)"))

    @Test fun curtoFicaInteiro() = assertEquals("Modo leve" to "", Extras.titleAndDetail("Modo leve"))

    @Test fun semCorte() = assertEquals("Pedir o PIN para mudar a HOME" to "", Extras.titleAndDetail("Pedir o PIN para mudar a HOME"))

    @Test fun doisPontosDentroDosParenteses() = assertEquals(
        "Lembretes da casa no alto da tela inicial no dia" to "Ex.: dia do lixo reciclável, com aviso na hora marcada",
        Extras.titleAndDetail("Lembretes da casa no alto da tela inicial no dia (ex.: dia do lixo reciclável), com aviso na hora marcada"))

    /** Japonês: parêntese largo sem espaço antes (TelasTest em japonês, 02/12/2026). */
    @Test fun parentesesLargos() = assertEquals("1 日の視聴時間" to "使い切ると許可したアプリだけが開きます",
        Extras.titleAndDetail("1 日の視聴時間（使い切ると許可したアプリだけが開きます）"))
}
