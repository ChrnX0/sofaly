package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/**
 * resources.arsc menor (04/12/2026): o build só leva as línguas do localeFilters (app/build.gradle.kts). A lista tem de
 * ser a das pastas values-* com textos do app, mais o inglês: língua nova sem entrar no filtro sumiria do APK sem aviso,
 * e língua do filtro sem pasta é sobra.
 */
class LocaleFiltersTest {
    private val res = listOf(File("src/main/res"), File("app/src/main/res")).first { it.isDirectory }
    private val gradle = listOf(File("build.gradle.kts"), File("app/build.gradle.kts")).first { it.isFile && it.readText().contains("localeFilters") }

    @Test fun filtroIgualAsPastasDeLingua() {
        // Pasta de língua = values-* com algum texto (a do klingon, modo nerd, só tem strings_tlh.xml).
        val pastas = res.listFiles()!!.filter { d -> d.name.startsWith("values-") && d.listFiles()!!.any { it.readText().contains("<string ") } }
            .map { it.name.removePrefix("values-") }.toSortedSet()
        val bloco = Regex("""localeFilters \+= listOf\(([^)]*)\)""").find(gradle.readText())!!.groupValues[1]
        val filtro = Regex("\"([^\"]+)\"").findAll(bloco).map { it.groupValues[1] }.toSortedSet()
        assertEquals("localeFilters = values-* + en", (pastas + "en").toSortedSet(), filtro)
    }
}
