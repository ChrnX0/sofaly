package br.paulo.tvlauncher

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Paulo, 14/12/2026: o celular é só um facilitador; nada que se faz no painel pode faltar na TV. Home Assistant,
 * Meu time e o roteador UniFi eram linhas que só abriam o QR do painel; agora abrem caixas na TV que gravam pelo
 * mesmo caminho do painel, e o QR fica dentro delas como "Ajustar no celular".
 */
class ConfigNaTvTest {
    private val abas = CodeSource.file("ConfigHomeNetworkTab.kt").readText()
    private val caixas = CodeSource.file("ConfigOnTvDialogs.kt").readText()

    @Test fun linhasNaoMandamMaisSoParaOCelular() {
        for (destino in listOf("CASA", "TIME", "ROTEADOR")) {
            assertFalse("linhaQr de $destino voltou", Regex("""linhaQr\(c,\s*DestinoPainel\.$destino\b""").containsMatchIn(abas))
        }
        assertTrue(abas.contains("casaNaTv()"))
        assertTrue(abas.contains("timeNaTv()"))
        assertTrue(abas.contains("roteadorNaTv()"))
    }

    @Test fun caixasGravamPeloMesmoCaminhoDoPainel() {
        for (chamada in listOf("CasaHA.configurar(", "CasaHA.trocarEndereco(", "LembretesTv.definirPalavras(",
            "UnifiArmazem.definirEndereco(", "UnifiArmazem.definirChave(", "UnifiArmazem.definirCertificado(",
            "UnifiArmazem.definirLigado(", "UnifiArmazem.definirAvisoNovos(")) {
            assertTrue("falta $chamada", caixas.contains(chamada))
        }
    }

    @Test fun celularSegueComoAtalhoDentroDeCadaCaixa() {
        for (destino in listOf("CASA", "TIME", "ROTEADOR")) {
            assertTrue("sem QR de $destino", caixas.contains("abrirQrPainel(DestinoPainel.$destino"))
        }
        // Token e chave são segredos: atrás do PIN, como no painel.
        assertTrue(Regex("""fun ConfigLauncherActivity\.casaNaTv\(\)[\s\S]{0,200}pedirPinParental""").containsMatchIn(caixas))
        assertTrue(Regex("""fun ConfigLauncherActivity\.roteadorNaTv\(\)[\s\S]{0,200}pedirPinParental""").containsMatchIn(caixas))
    }

    /**
     * definirEndereco grava com commit() e definirChave cifra no Keystore (binder) e grava com commit(): no OK da
     * caixa isso rodava na thread da tela (revisão da Depuração, 15/12/2026). Cada chamada com valor tem que estar
     * dentro de um leitura.execute (a fila que grava), como casaNaTv/timeNaTv já faziam.
     */
    @Test fun gravacoesDoRoteadorFicamForaDaThreadDaTela() {
        for (f in listOf("roteadorEndereco", "roteadorChave")) {
            val corpo = Regex("""fun ConfigLauncherActivity\.$f\(\)[\s\S]*?\n}""").find(caixas)?.value ?: error("sem $f")
            val exec = corpo.indexOf("leitura.execute")
            assertTrue("$f sem leitura.execute", exec >= 0)
            for (m in Regex("""UnifiArmazem\.definir(Endereco|Chave)\(""").findAll(corpo)) {
                assertTrue("$f: ${m.value} fora do leitura.execute", m.range.first > exec)
            }
        }
    }
}
