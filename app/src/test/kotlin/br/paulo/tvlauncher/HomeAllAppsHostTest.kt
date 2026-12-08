package br.paulo.tvlauncher

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * O que a tela "Todos os apps" pede à HOME para cada card (o host, o banner, a ficha, o menu de segurar OK e liberar
 * os escondidos) mora em HomeAllAppsHost.kt (refatoração G, 08/12/2026): HomeAllApps.kt fica com abrir, fechar e
 * montar a tela. Guarda contra o host voltar a se espalhar pelos dois arquivos.
 */
class HomeAllAppsHostTest {
    private val host = listOf(
        "fun MainActivity.bannerTodos(", "fun MainActivity.infoTodos(", "fun MainActivity.liberarEscondidos(",
        "fun MainActivity.menuTodos(", "fun novoHostTodos(",
    )

    @Test fun oHostMoraNumArquivoSo() {
        val todos = CodeSource.file("HomeAllApps.kt").readText()
        val arquivo = CodeSource.file("HomeAllAppsHost.kt").readText()
        host.forEach {
            assertTrue("sumiu do host: $it", it in arquivo)
            assertFalse("voltou para HomeAllApps.kt: $it", it in todos)
        }
    }

    @Test fun osEscondidosAindaPedemOPinDoDono() {
        val arquivo = CodeSource.file("HomeAllAppsHost.kt").readText()
        assertTrue("liberar os escondidos deixou de pedir o PIN do dono",
            "internal fun MainActivity.liberarEscondidos() = comPinDoDono(getString(R.string.aa_pin_title)) {" in arquivo)
        val menu = arquivo.substringAfter("internal fun MainActivity.menuTodos(").substringBefore("\n}")
        assertTrue("o menu do card não pede mais o PIN da trava", "if (TravaHome.precisaPin(this)) { TravaHome.comPin(this) { menuTodos(card) }; return }" in menu)
    }
}
