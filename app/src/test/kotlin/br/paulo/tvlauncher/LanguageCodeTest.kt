package br.paulo.tvlauncher

import br.paulo.tvlauncher.player.InfoExterna
import br.paulo.tvlauncher.player.TraktDetails
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit

/** Os três códigos aposentados que o Android antigo ainda devolve não podem sair do app (24/12/2026). */
class LanguageCodeTest {
    @Test fun codigosAntigosViramOsDeHoje() {
        assertEquals("id", LanguageCode.modern("in"))
        assertEquals("he", LanguageCode.modern("IW"))
        assertEquals("yi", LanguageCode.modern("ji"))
        assertEquals("pt", LanguageCode.modern("pt"))
        assertEquals("nb", LanguageCode.modern("nb"))
        assertEquals("", LanguageCode.modern(""))
    }

    /**
     * O JDK daqui já devolve "id"; o do Android antigo, "in". A mesma JVM com `java.locale.useOldISOCodes=true` se comporta
     * como ele, mas isso só se escolhe ao abrir a JVM: por isso as perguntas ao TMDB e ao Trakt rodam num processo à parte.
     */
    @Test fun numaTvEmIndonesioComJavaAntigoOTmdbEOTraktRecebemId() {
        val args = File.createTempFile("language", ".args").apply {
            deleteOnExit()
            writeText("-cp\n\"" + System.getProperty("java.class.path").replace("\\", "\\\\") + "\"\n")
        }
        val p = ProcessBuilder(File(System.getProperty("java.home"), "bin/java").path, "-Djava.locale.useOldISOCodes=true",
            "@${args.path}", OldJavaLocale::class.java.name).redirectErrorStream(true).start()
        // Só as três últimas: a JVM pode avisar antes que leu opções do ambiente ("Picked up JAVA_TOOL_OPTIONS").
        val saida = p.inputStream.bufferedReader().readText().trim().lines().takeLast(3)
        p.waitFor(30, TimeUnit.SECONDS)
        assertEquals("a JVM à parte não imitou o Java antigo: $saida", "in", saida.first())
        assertEquals(listOf("id-ID", "id/id"), saida.drop(1))
    }
}

/** O processo à parte de [LanguageCodeTest]. */
object OldJavaLocale {
    @JvmStatic fun main(args: Array<String>) {
        val l = Locale.forLanguageTag("id-ID")
        println(l.language)
        println(InfoExterna.idiomaTmdb(l))
        println(TraktDetails.idioma(l).let { it.first + "/" + it.second })
    }
}
