package br.paulo.tvlauncher

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * O que se faz com um app da cruz (menu de segurar OK, abrir, congelar sob demanda pelo menu, contagem de aberturas e
 * fixados) mora em HomeAppActions.kt (refatoração G, 08/12/2026): HomeAllApps.kt fica com a tela "Todos os apps", o
 * congelamento e as pastas. Guarda contra as ações voltarem a se espalhar pelos dois arquivos.
 */
class HomeAppActionsTest {
    private val acoes = listOf(
        "fun MainActivity.menuAppCruz(", "fun MainActivity.mudarSobDemanda(", "fun MainActivity.avisarOculto(",
        "fun MainActivity.abrir(", "fun MainActivity.abrirSemTrava(", "fun MainActivity.prefsApps(",
        "fun MainActivity.contarAbertura(", "fun MainActivity.lerFrequencia(", "fun MainActivity.frequenciaApps(",
        "fun MainActivity.fixadosCruz(", "fun MainActivity.guardarFixadosCruz(",
    )

    @Test fun asAcoesMoramNumArquivoSo() {
        val todos = CodeSource.file("HomeAllApps.kt").readText()
        val acoesApp = CodeSource.file("HomeAppActions.kt").readText()
        acoes.forEach {
            assertTrue("sumiu das ações do app: $it", it in acoesApp)
            assertFalse("voltou para HomeAllApps.kt: $it", it in todos)
        }
    }

    @Test fun abrirAindaPassaPelaTravaEContaAAbertura() {
        val acoesApp = CodeSource.file("HomeAppActions.kt").readText()
        val abrir = acoesApp.substringAfter("internal fun MainActivity.abrir(").substringBefore("\n}")
        assertTrue("abrir não pede mais o PIN do cartão travado", "CardMenu.isLocked(this, pacote)" in abrir)
        val semTrava = acoesApp.substringAfter("private fun MainActivity.abrirSemTrava(").substringBefore("\n}")
        assertTrue("abrir não conta mais a abertura", "contarAbertura(pacote)" in semTrava)
        assertTrue("o congelado sob demanda não abre mais pelo OnDemandTv", "OnDemandTv.open(this, pacote)" in semTrava)
    }
}
