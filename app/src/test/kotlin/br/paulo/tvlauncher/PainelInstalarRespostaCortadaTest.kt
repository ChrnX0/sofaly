package br.paulo.tvlauncher

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Instalar APK pelo painel: resposta 200 cortada pela rede não pode virar "undefined undefined instalado.". */
class PainelInstalarRespostaCortadaTest {
    @Test fun semNomeNaRespostaMostraErroEmVezDeUndefined() {
        val js = listOf("src/main/assets/painel/app.js", "app/src/main/assets/painel/app.js").map(::File).first { it.isFile }.readText()
        val guarda = js.indexOf("if (!r.nome)")
        val uso = js.indexOf("`\${r.nome} \${r.versao} instalado.`")
        assertTrue("falta a guarda de r.nome", guarda > 0)
        assertTrue("a guarda precisa vir antes de usar r.nome", uso > guarda)
        assertTrue(js.substring(guarda, uso).contains("RESPOSTA_INCOMPLETA"))
    }
}
