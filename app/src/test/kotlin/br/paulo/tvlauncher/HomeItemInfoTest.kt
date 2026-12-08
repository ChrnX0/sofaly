package br.paulo.tvlauncher

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * O que um item da cruz diz (o pacote por trás dele, a vitrine do app, o "Continuar" de cada mundo e as linhas do canal
 * de TV) mora em HomeItemInfo.kt (refatoração G, 08/12/2026): HomeMotion.kt fica com o movimento, a arte do item e
 * atualizarCruz. Guarda contra essas funções voltarem a se espalhar pelos dois arquivos.
 */
class HomeItemInfoTest {
    private val funcoes = listOf(
        "fun MainActivity.pacoteDoItem(", "fun MainActivity.vitrineDoItem(", "fun MainActivity.itemContinuar(",
        "fun MainActivity.linhaAgoraTv(", "fun MainActivity.linhasTvCruz(",
    )

    @Test fun asFuncoesMoramNumArquivoSo() {
        val motion = CodeSource.file("HomeMotion.kt").readText()
        val info = CodeSource.file("HomeItemInfo.kt").readText()
        funcoes.forEach {
            assertTrue("sumiu de HomeItemInfo.kt: $it", it in info)
            assertFalse("voltou para HomeMotion.kt: $it", it in motion)
        }
    }

    @Test fun oContinuarAindaRetomaOMaisRecenteDoMundo() {
        val info = CodeSource.file("HomeItemInfo.kt").readText()
        val cont = info.substringAfter("internal fun MainActivity.itemContinuar(").substringBefore("\n}")
        assertTrue("o Continuar não ordena mais pelos recentes do mundo", "CruzLogica.recentes(lista, MainActivity.CONTINUAR_MAX)" in cont)
        assertTrue("o Continuar não leva mais a barra e a situação do item", "progresso = r.progresso, situacao = r.situacao" in cont)
    }
}
