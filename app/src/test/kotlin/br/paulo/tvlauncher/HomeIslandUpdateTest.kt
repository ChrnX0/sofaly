package br.paulo.tvlauncher

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * O que a Ilha mostra a cada leitura (fila, crescer, anúncio do leitor de tela, evento da vez, transições) mora em
 * HomeIslandUpdate.kt (refatoração G, 08/12/2026): HomeIsland.kt fica com a montagem da pílula (as asas em HomeIslandWings.kt) e a leitura das
 * fontes. Crescer e anunciar ao leitor de tela foram para HomeIslandGrow.kt (14/12/2026). Guarda contra a atualização
 * voltar a se espalhar pelos arquivos.
 */
class HomeIslandUpdateTest {
    private val atualizacao = listOf(
        "fun MainActivity.atualizarIlha(", "fun MainActivity.aplicarIlha(", "fun MainActivity.mostrarGrupoDoEvento(", "fun MainActivity.transicaoNaIlha(",
        "fun MainActivity.refazerIlhaDepois(", "fun MainActivity.abrirIlhaAoAcordar(",
    )
    private val crescer = listOf(
        "fun MainActivity.crescerIlha(", "fun MainActivity.ilhaCortada(", "fun MainActivity.crescerIlhaTexto(",
        "fun MainActivity.anunciarIlha(", "fun MainActivity.anunciarIlhaPendente(",
    )

    @Test fun aAtualizacaoMoraNumArquivoSo() {
        val ilha = CodeSource.file("HomeIsland.kt").readText()
        val update = CodeSource.file("HomeIslandUpdate.kt").readText()
        atualizacao.forEach {
            assertTrue("sumiu da atualização: $it", it in update)
            assertFalse("voltou para HomeIsland.kt: $it", it in ilha)
        }
    }

    @Test fun crescerEAnunciarMoramNoArquivoDeles() {
        val ilha = CodeSource.file("HomeIsland.kt").readText()
        val update = CodeSource.file("HomeIslandUpdate.kt").readText()
        val grow = CodeSource.file("HomeIslandGrow.kt").readText()
        crescer.forEach {
            assertTrue("sumiu do crescer: $it", it in grow)
            assertFalse("voltou para HomeIslandUpdate.kt: $it", it in update)
            assertFalse("voltou para HomeIsland.kt: $it", it in ilha)
        }
        atualizacao.forEach { assertFalse("foi para o crescer: $it", it in grow) }
        val atualizar = update.substringAfter("internal fun MainActivity.atualizarIlha()").substringBefore("\n}")
        assertTrue("atualizarIlha não faz mais a ilha crescer", "crescerIlha(novo)" in atualizar)
        assertTrue("atualizarIlha não anuncia mais a fila", "anunciarIlha(pilula, desc)" in atualizar)
    }

    @Test fun aMontagemAindaPedeAPrimeiraLeitura() {
        val ilha = CodeSource.file("HomeIsland.kt").readText()
        val montar = ilha.substringAfter("internal fun MainActivity.montarIlha(").substringBefore("\n}")
        assertTrue("montarIlha não chama mais atualizarIlha", "atualizarIlha()" in montar)
        val update = CodeSource.file("HomeIslandUpdate.kt").readText()
        val atualizar = update.substringAfter("internal fun MainActivity.atualizarIlha()").substringBefore("\n}")
        assertTrue("atualizarIlha não pinta mais o trilho", "pintarTrilho(" in atualizar)
        assertTrue("atualizarIlha não aplica mais o evento", "aplicarIlha()" in atualizar)
    }
}
