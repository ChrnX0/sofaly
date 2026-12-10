package br.paulo.tvlauncher

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Envio com progresso do painel: rede parada sem cair não deixa "Enviando…" para sempre. */
class PainelEnvioParadoTest {
    @Test fun envioSemByteNovoPor60sAbortaEParaQuandoOEnvioTermina() {
        val js = listOf("src/main/assets/painel/app.js", "app/src/main/assets/painel/app.js").map(::File).first { it.isFile }.readText()
        val ini = js.indexOf("function enviarComProgresso(")
        val fim = js.indexOf("async function exigirPinRecente")
        val f = js.substring(ini, fim)
        assertTrue(f.contains("setTimeout(() => { x.abort(); reject(new Error(CAIU)); }, 60000)"))
        assertTrue("o prazo reinicia a cada progresso", f.contains("x.upload.onprogress = (ev) => { vigiar();"))
        assertTrue("termina o envio: quem demora é a TV", f.contains("x.upload.onload = () => clearTimeout(parado)"))
        assertTrue(f.contains("x.onloadend = () => clearTimeout(parado)"))
    }
}
