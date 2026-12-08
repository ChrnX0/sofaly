package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * O "mudou algo lá fora?" da volta à HOME tem uma fonte só, motivoDeRecriar em HomePreview (refatoração G, 08/12/2026):
 * o onResume recria com o motivo e a prévia (aparenciaMudou) pergunta o mesmo, na mesma ordem.
 */
class HomeRecreateReasonTest {
    private val previa get() = CodeSource.file("HomePreview.kt").readText()
    private val motivo get() = previa.substringAfter("internal fun MainActivity.motivoDeRecriar(): String? {").substringBefore("\n}\n")

    @Test fun oOnResumeSoPerguntaUmaVez() {
        val r = CodeSource.file("HomeResumePause.kt").readText().substringAfter("internal fun MainActivity.voltarAFrente()").substringBefore("internal fun MainActivity.sairDaFrente()")   // o corpo do onResume mora em HomeResumePause (08/12/2026)
        assertTrue(r.contains("motivoDeRecriar()?.let { recriar(it); return }"))
        for (x in listOf("recriar(\"tema\")", "recriar(\"idioma\")", "recriar(\"fundo\")", "recriar(\"layout\")", "aparencia.assinaturaLayout", "aparencia.assinaturaFundo"))
            assertFalse("$x voltou ao onResume (vai em motivoDeRecriar)", r.contains(x))
        // Antes do Modo simples, como antes: a HOME refeita é a que abre a tela de cards grandes.
        assertTrue(r.indexOf("motivoDeRecriar()") < r.indexOf("ModoSimples.ligado(this)"))
    }

    @Test fun mesmasPerguntasNaMesmaOrdem() {
        val m = motivo
        val ordem = listOf("Tema.atual(this) != tema) return \"tema\"", "idiomaAtual() != aparencia.idiomaMontado) return \"idioma\"",
            "!= aparencia.assinaturaFundo) return \"fundo\"", "assinaturaDoLayout() != aparencia.assinaturaLayout) return \"layout\"", "return null")
        val pos = ordem.map { m.indexOf(it) }
        assertFalse("faltou em motivoDeRecriar: ${ordem.filterIndexed { i, _ -> pos[i] < 0 }}", pos.any { it < 0 })
        assertEquals("ordem das perguntas", pos.sorted(), pos)
        assertTrue(previa.contains("internal fun MainActivity.aparenciaMudou(): Boolean = motivoDeRecriar() != null"))
    }
}
