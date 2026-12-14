package br.paulo.onetv.celular

import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File

/**
 * Alto contraste (caça 14/12/2026): `altoContraste = altoContraste || sistema` nunca voltava a falso; quem desligava o
 * "Texto em alto contraste" com o app aberto seguia vendo bordas e letras de alto contraste até o processo morrer.
 */
class VisualContrasteTest {
    private val raiz = listOf(File(".."), File(".")).first { File(it, "celular/src/main/res/values").isDirectory }
    private val fonte = File(raiz, "celular/src/main/kotlin/br/paulo/onetv/celular/Visual.kt").readText()

    @Test fun contrasteNaoGrudaDeUmaTelaParaOutra() {
        assertFalse("altoContraste não pode se manter ligado por conta própria",
            Regex("altoContraste\\s*=\\s*altoContraste\\s*\\|\\|").containsMatchIn(fonte))
    }
}
