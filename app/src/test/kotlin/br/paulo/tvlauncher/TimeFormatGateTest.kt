package br.paulo.tvlauncher

import br.paulo.tvlauncher.network.InternetEmUmaFrase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

/**
 * Hora em texto só por [TimeText] (24/12/2026): o `DateFormat.getTimeFormat` do Android ignora o 12/24 h escolhido em
 * Aparência, e a barra dizia "3:40" ao lado do cartão "Desliga às 22:17". Eram 17 textos; este portão fecha a causa.
 */
class TimeFormatGateTest {
    private val antes = TimeText.patternSource
    @After fun volta() { TimeText.patternSource = antes }

    @Test fun nenhumaHoraPeloFormatoDoAndroid() {
        val achados = CodeSource.all().filter { it.isFile && it.name.endsWith(".kt") }.toList().flatMap { f ->
            f.readLines().mapIndexedNotNull { i, l ->
                val t = l.trimStart()
                if (!t.startsWith("*") && !t.startsWith("/*") && "getTimeFormat(" in l.substringBefore("//")) "${f.name}:${i + 1}: $t" else null
            }
        }
        assertTrue("Use TimeText.clock(ms) no lugar de DateFormat.getTimeFormat:\n" + achados.joinToString("\n"), achados.isEmpty())
    }

    @Test fun aFraseDaInternetSegueORelogio() {
        val t = 15L * 3_600_000 + 40 * 60_000   // 15:40 UTC
        TimeText.patternSource = { "HH:mm" }
        assertTrue(InternetEmUmaFrase.quando(t, t, ZoneOffset.UTC).endsWith("15:40"))
        TimeText.patternSource = { "h:mm" }
        val frase = InternetEmUmaFrase.quando(t, t, ZoneOffset.UTC)
        assertEquals("a frase ficou em 24 h: $frase", "3:40", frase.takeLast(5).trim())
    }
}
