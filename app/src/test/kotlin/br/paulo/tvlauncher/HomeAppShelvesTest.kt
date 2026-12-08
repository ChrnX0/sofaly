package br.paulo.tvlauncher

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * As prateleiras da tela "Todos os apps" (em qual cada app mora, as escolhidas à mão, nome, cor do mundo e "Mover
 * para…") moram em HomeAppShelves.kt (refatoração G, 08/12/2026): HomeAllApps.kt fica com a tela; o host, em HomeAllAppsHost.kt.
 * Guarda contra as prateleiras voltarem a se espalhar pelos dois arquivos.
 */
class HomeAppShelvesTest {
    private val prateleiras = listOf(
        "fun MainActivity.prateleira(", "fun MainActivity.prateleirasManuais(", "fun MainActivity.nomePrateleira(",
        "fun MainActivity.corPrateleira(", "fun MainActivity.moverPrateleira(",
    )

    @Test fun asPrateleirasMoramNumArquivoSo() {
        val todos = CodeSource.file("HomeAllApps.kt").readText()
        val shelves = CodeSource.file("HomeAppShelves.kt").readText()
        prateleiras.forEach {
            assertTrue("sumiu das prateleiras: $it", it in shelves)
            assertFalse("voltou para HomeAllApps.kt: $it", it in todos)
        }
    }

    @Test fun moverAindaGuardaAEscolhaAMao() {
        val shelves = CodeSource.file("HomeAppShelves.kt").readText()
        val mover = shelves.substringAfter("internal fun MainActivity.moverPrateleira(").substringBefore("\n}")
        assertTrue("mover de prateleira deixou de gravar a escolha", "prefsApps().edit().putString(\"shelves\", AppShelf.toJson(m)).apply()" in mover)
    }
}
