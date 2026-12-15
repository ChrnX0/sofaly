package br.paulo.tvlauncher.home

import br.paulo.tvlauncher.CodeSource
import java.lang.reflect.Modifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * As medidas da cruz moram só no CrossMeasures (:ui). Até 14/12/2026 o companion da HomeCruz guardava uma cópia igual,
 * de quando a HomeCruz ficava no :app, e este teste comparava os dois lados. A HomeCruz foi para o :ui em 02/12/2026, a
 * cópia saiu e o teste agora garante que ela não volta: a HomeCruz não declara nenhuma medida em maiúsculas (nem em
 * companion, nem estática), e o CrossMeasures continua com todas as que a HOME e as outras cruzes leem.
 */
class CrossMeasuresTest {
    private val nome = Regex("[A-Z][A-Z0-9_]*")

    @Test fun homeCruzNaoGuardaCopiaDasMedidas() {
        assertTrue("HomeCruz não tem companion", HomeCruz::class.java.declaredClasses.none { it.simpleName == "Companion" })
        val estaticas = HomeCruz::class.java.declaredFields
            .filter { Modifier.isStatic(it.modifiers) && nome.matches(it.name) }.map { it.name }
        assertEquals("medidas estáticas na HomeCruz", emptyList<String>(), estaticas)
        val fonte = CodeSource.file("HomeCruz.kt").readText()
        assertTrue("HomeCruz não declara companion", "companion object" !in fonte)
    }

    @Test fun crossMeasuresTemTodasAsMedidas() {
        val c = CrossMeasures::class.java
        val nomes = (c.declaredFields.filter { Modifier.isStatic(it.modifiers) }.map { it.name } +
            c.declaredMethods.filter { it.parameterCount == 0 && it.name.startsWith("get") }.map { it.name.removePrefix("get") })
            .filter { nome.matches(it) && it != "INSTANCE" }.toSet()
        for (n in listOf("LINHA", "COLUNA", "ICONE_L", "ICONE_A", "SUB_LINHAS", "TEXTO_MAX", "ALFA_COLUNA",
            "REPETICAO_RAPIDA", "SOM_A_CADA", "MOVER_AVISO_MS", "NAO_ABRIU_MS", "COR_SUB"))
            assertTrue("CrossMeasures.$n", n in nomes)
        assertTrue("as 42 medidas (${nomes.size})", nomes.size >= 42)
    }
}
