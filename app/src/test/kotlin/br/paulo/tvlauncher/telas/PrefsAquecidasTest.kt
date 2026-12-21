package br.paulo.tvlauncher.telas

import android.app.Activity
import br.paulo.tvlauncher.CodeSource
import br.paulo.tvlauncher.ConfigLauncherActivity
import br.paulo.tvlauncher.MainActivity
import br.paulo.tvlauncher.PrefsWarmup
import br.paulo.tvlauncher.AlarmesActivity
import br.paulo.tvlauncher.PainelRapidoActivity
import br.paulo.tvlauncher.telas.UsoVigiado.D
import br.paulo.tvlauncher.telas.UsoVigiado.U
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * A 1ª leitura de preferências não para a thread da tela (09/12/2026, PrefsWarmup.kt). Numa TV em uso quase todo
 * arquivo de shared_prefs já existe; aqui cada nome que o código usa ganha um arquivo de verdade no disco, como na TV.
 * [semAquecer] prova que o vigia (VigiaDisco.cargaPrefs) vê a espera; [aquecidas] roda o PrefsWarmup como depois do
 * 1º quadro da HOME e abre as telas que mais leem preferências: nenhuma pode esperar o disco.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class PrefsAquecidasTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @After fun limpa() { VigiaDisco.desligar(); DadosDeTeste.limpar() }

    /** Um arquivo pequeno e válido para cada nome entre aspas dos arquivos que usam SharedPreferences (sobra não faz mal). */
    private fun gravarArquivos(): Int {
        val pasta = File(app.applicationInfo.dataDir, "shared_prefs").apply { mkdirs() }
        val nomes = CodeSource.all().map { it.readText() }.filter { "SharedPreferences" in it }.flatMap { s ->
            Regex("""getSharedPreferences\(\s*"([a-z0-9_]+)"""").findAll(s).map { it.groupValues[1] } +
                Regex("""(?:val|var) [A-Za-z_]+\s*=\s*"([a-z][a-z0-9_]+)"""").findAll(s).map { it.groupValues[1] }
        }.toSet()
        nomes.forEach { n ->
            val f = File(pasta, "$n.xml")
            if (!f.exists()) f.writeText("<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>\n    <string name=\"vigia_prefs\">1</string>\n</map>\n")
        }
        return nomes.size
    }

    private val telas: List<Pair<Class<out Activity>, Int?>> = listOf(MainActivity::class.java to null, PainelRapidoActivity::class.java to null,
        AlarmesActivity::class.java to null) + (0..8).map { ConfigLauncherActivity::class.java to it }

    private fun esperasPrefs(): String = telas.joinToString("") { (cls, aba) ->
        UsoVigiado.vigiar(cls, dados = false, listOf(D, D, U), extras = { i -> aba?.let { i.putExtra(ConfigLauncherActivity.EXTRA_ABA, it) } })
            .lines().filter { "1ª carga prefs" in it }.joinToString("") { "${cls.simpleName}${aba?.let { " aba $it" } ?: ""}: $it\n" }
    }

    @Test fun semAquecer() {
        assertTrue(gravarArquivos() > 50)
        val achado = esperasPrefs()
        println("vigia sem aquecer:\n$achado")
        assertTrue("o vigia não viu nenhuma espera de 1ª carga: ele quebrou ou as telas pararam de ler preferências", achado.lines().size > 10)
    }

    /** Sem esta chamada o [aquecidas] passaria e a TV continuaria esperando: o aquecimento sobe depois do 1º quadro. */
    @Test fun ligadoDepoisDoPrimeiroQuadro() {
        val corpo = CodeSource.file("LauncherApp.kt").readText().substringAfter("private fun ligarDepoisDaHome()")
        assertTrue("LauncherApp.ligarDepoisDaHome não chama PrefsWarmup.aquecerNoFundo", "PrefsWarmup.aquecerNoFundo(this)" in corpo.substringBefore("\n    }\n"))
    }

    @Test fun aquecidas() {
        gravarArquivos()
        val lidos = PrefsWarmup.aquecer(app)
        assertTrue("aqueceu só $lidos arquivos", lidos > 50)
        val achado = esperasPrefs()
        assertTrue("1ª carga de preferências na thread da tela mesmo depois do PrefsWarmup:\n$achado", achado.isBlank())
    }
}
