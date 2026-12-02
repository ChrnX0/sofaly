package br.paulo.tvlauncher.image

import br.paulo.tvlauncher.CodeSource
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A régua guarda o dono de cada cache numa referência FRACA (ImageLedger.registerCache). Um `object` não pode se
 * registrar com `this`: no APK o R8 tira o campo INSTANCE (os métodos viram estáticos), o object fica só na referência
 * fraca e o GC o limpa; foi o que fez a linha ImageCache sumir da leveza na Sala (Revisão, 02/12/2026). O dono tem de
 * ser um campo que o código lê (no ImageCache, a memória).
 */
class LedgerOwnerTest {
    @Test fun objectNaoSeRegistraComThis() {
        val ruins = CodeSource.all().filter { f ->
            val s = f.readText()
            Regex("""registerCache\([^)]*,\s*this\)""").containsMatchIn(s) && Regex("""(?m)^(internal |private )?object \w+""").containsMatchIn(s)
        }.map { it.name }.toList()
        assertTrue("object registrado com this na régua (o R8 deixa o dono só na referência fraca): $ruins", ruins.isEmpty())
    }
}
