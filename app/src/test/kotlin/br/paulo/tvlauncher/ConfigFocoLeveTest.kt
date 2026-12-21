package br.paulo.tvlauncher

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Configurações travando ao andar com o controle (p99 de 900 ms, Sala, 16/12/2026): cada ▲▼ no menu repintava todos
 * os itens (fundos novos + troca de fonte = novo layout) e refazia a barra de dicas, que nem aparece (fica GONE).
 * Fica pregado que item sem mudança não é repintado, que a barra igual não é refeita e que a montagem do grupo/aba
 * tem marca de atrace para medir na TV.
 */
class ConfigFocoLeveTest {
    @Test fun itemDoMenuSemMudancaNaoRepinta() {
        val t = CodeSource.file("ConfigLauncherActivity.kt").readText()
        assertTrue("pintarItemMenu sem a chave do último estado", "if (pintado[t] == chave) return" in t)
        assertTrue("chave sem o jeito do foco", "Estilo.focoAtual(this).ordinal" in t)
        assertTrue("sem marca cfg:grupo", "Trace.beginSection(\"cfg:grupo\")" in t)
        assertTrue("sem marca cfg:aba", "Trace.beginSection(\"cfg:aba\")" in t)
    }

    @Test fun barraDeDicasIgualNaoERefeita() {
        val t = CodeSource.file("ConfigKeys.kt").readText()
        assertTrue("mostrarDica refaz a barra mesmo igual", "dica.getChildAt(0).tag == chave) return" in t)
        assertTrue("barra nova sem a chave", "barra.tag = chave" in t)
    }
}
