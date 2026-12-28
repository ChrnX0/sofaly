package br.paulo.tvlauncher

import android.app.Application
import br.paulo.tvlauncher.observer.AppTexts
import br.paulo.tvlauncher.observer.SofyPrivacy
import br.paulo.tvlauncher.resources.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * Os textos do app que a IA pode ler (#2427, 28/12/2026). Nos testes não há R8, então ler os campos de `R.string` funciona
 * aqui e falha calado na TV: o portão no fim proíbe esse caminho no código do app inteiro.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "pt")
@ConscryptMode(ConscryptMode.Mode.OFF)
class AppTextsTest {
    private val ctx get() = RuntimeEnvironment.getApplication()

    @Test fun achaTodosOsTextosDoApp() {
        val lidos = AppTexts.all(ctx).toSet()
        val campos = R.string::class.java.fields.map { ctx.getString(it.getInt(null)) }
        assertTrue("poucos campos: ${campos.size}", campos.size > 3000)
        assertEquals("textos que a leitura não achou", emptyList<String>(), campos.filter { it !in lidos }.take(5))
    }

    /** A caixa "Em uma frase" como estava na Sala em 28/12/2026, com o vocabulário de verdade. */
    @Test fun caixaDoDiagnosticoVaiInteiraParaAIa() {
        val v = SofyPrivacy.Vocabulary(AppTexts.all(ctx))
        val visto = SofyPrivacy.line("✓  Em uma frase\nEstá tudo ok: Wi-Fi, internet e busca de endereços respondem. Sem quedas nas últimas 24 h.\n" +
            "Wi-Fi: -59 dBm · internet sem busca de endereços: 19 ms · busca de endereços sem cache: 171 ms (Cloudflare (bloqueia malware)) · " +
            "página de teste: ok em 175 ms · roteador: vê a internet ok (10 ms) · histórico: 316 medições em 24 h", v)
        assertTrue(visto, visto.endsWith("histórico: 316 medições em 24 h"))
        assertTrue(visto, visto.contains("Wi-Fi: -59 dBm"))
        // O que não é do app continua escondido, também com o vocabulário inteiro.
        assertEquals("14:30 ${SofyPrivacy.MASK}", SofyPrivacy.line("14:30 Dentista da Ana", v))
        assertEquals(SofyPrivacy.MASK, SofyPrivacy.line("Reunião com João Silva", v))
    }

    @Test fun ninguemListaOsCamposDeR() {
        val proibido = Regex("""\bR\.\w+::class""")
        val achados = CodeSource.all().filter { it.isFile && it.name.endsWith(".kt") }.toList().flatMap { f ->
            f.readLines().mapIndexedNotNull { i, l -> if (proibido.containsMatchIn(l)) "${f.name}:${i + 1}: ${l.trim()}" else null } }
        assertTrue("O R8 apaga os campos de R no APK publicado; use AppTexts.all:\n" + achados.joinToString("\n"), achados.isEmpty())
    }
}
