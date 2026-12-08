package br.paulo.tvlauncher

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * O que a Ilha mostra a cada leitura (fila, crescer, anúncio do leitor de tela, evento da vez, transições) mora em
 * HomeIslandUpdate.kt (refatoração G, 08/12/2026): HomeIsland.kt fica com a montagem da pílula (as asas em HomeIslandWings.kt) e a leitura das
 * fontes. Guarda contra a atualização voltar a se espalhar pelos dois arquivos.
 */
class HomeIslandUpdateTest {
    private val atualizacao = listOf(
        "fun MainActivity.atualizarIlha(", "fun MainActivity.crescerIlha(", "fun MainActivity.ilhaCortada(",
        "fun MainActivity.crescerIlhaTexto(", "fun MainActivity.anunciarIlha(", "fun MainActivity.anunciarIlhaPendente(",
        "fun MainActivity.aplicarIlha(", "fun MainActivity.mostrarGrupoDoEvento(", "fun MainActivity.transicaoNaIlha(",
        "fun MainActivity.refazerIlhaDepois(", "fun MainActivity.abrirIlhaAoAcordar(",
    )

    @Test fun aAtualizacaoMoraNumArquivoSo() {
        val ilha = CodeSource.file("HomeIsland.kt").readText()
        val update = CodeSource.file("HomeIslandUpdate.kt").readText()
        atualizacao.forEach {
            assertTrue("sumiu da atualização: $it", it in update)
            assertFalse("voltou para HomeIsland.kt: $it", it in ilha)
        }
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
