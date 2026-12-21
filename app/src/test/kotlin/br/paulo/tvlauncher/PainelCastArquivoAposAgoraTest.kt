package br.paulo.tvlauncher

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Enviar um arquivo depois de transmitir "o que toca" (10/12/2026): CastToTv.enviar para a transmissão do :player, mas o painel
 * seguia achando que o estado morava lá e o fim ou a falha do arquivo aparecia como "parada". Confere que o envio de arquivo
 * devolve o estado a este processo antes de enviar.
 */
class PainelCastArquivoAposAgoraTest {
    private val fonte = CodeSource.file("PanelCast.kt").readText()

    @Test fun envioDeArquivoTiraOEstadoDoPlayer() {
        val bloco = fonte.substringAfter("ultimoEstado = \"enviando\"").substringBefore("CastToTv.enviar(app, destino, job)")
        assertTrue(bloco.contains("noPlayer = false"))
    }

    @Test fun envioDoQueTocaNaoHerdaFalhaDeArquivo() {
        val bloco = fonte.substringAfter("if (q[\"de\"] == \"agora\") {").substringBefore("val r = pedirAoPlayer")
        assertTrue(bloco.contains("ultimoEstado = \"\""))
    }
}
