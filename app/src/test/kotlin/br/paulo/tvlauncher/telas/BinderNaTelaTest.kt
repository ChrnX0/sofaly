package br.paulo.tvlauncher.telas

import android.app.Activity
import br.paulo.tvlauncher.AlarmesActivity
import br.paulo.tvlauncher.ConfigLauncherActivity
import br.paulo.tvlauncher.MainActivity
import br.paulo.tvlauncher.PainelRapidoActivity
import br.paulo.tvlauncher.telas.UsoVigiado.D
import br.paulo.tvlauncher.telas.UsoVigiado.U
import br.paulo.tvlauncher.CodeSource
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode

/**
 * Abrir as telas principais não faz a thread da tela esperar o system_server (caça de esperas, 09/12/2026). [BinderVigia]
 * anota as chamadas ao PackageManager e aos provedores feitas na thread da tela; as que NÃO têm cache no Android (cada
 * uma atravessa o binder e, nas listas, varre todos os apps da TV) não podem aparecer ao abrir. getPackageInfo e
 * getApplicationInfo ficam de fora da proibição: o Android 13+ guarda a resposta no próprio processo.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi", shadows = [BinderVigiaPm::class, BinderVigiaCr::class])
class BinderNaTelaTest {
    @After fun limpa() { BinderVigia.ligado = false; VigiaDisco.desligar(); DadosDeTeste.limpar() }

    private val telas: List<Pair<Class<out Activity>, Int?>> = listOf(MainActivity::class.java to null, PainelRapidoActivity::class.java to null,
        AlarmesActivity::class.java to null) + (0..8).map { ConfigLauncherActivity::class.java to it } +
        listOf("LiveTvActivity", "LiveTvListActivity", "FilmesActivity", "SeriesActivity", "VodActivity", "ServicosFilmesActivity",
            "StorageActivity", "MidiaRedeActivity", "DocumentPickerActivity", "RadioActivity", "PodcastsActivity", "JogosActivity",
            "BuscaActivity", "ExtrasActivity", "PrevisaoActivity", "PluginsActivity", "RotinasActivity")
            .map { @Suppress("UNCHECKED_CAST") (Class.forName("br.paulo.tvlauncher.$it") as Class<out Activity>) to null }

    private val proibidas = listOf("queryIntentActivities", "queryIntentServices", "queryIntentContentProviders", "queryBroadcastReceivers", "resolveActivity", "getLaunchIntentForPackage",
        "getLeanbackLaunchIntentForPackage", "getInstalledPackages", "getInstalledApplications", "getApplicationIcon",
        "getActivityIcon", "ContentResolver.")

    @Test fun abrirSemEsperarOSistema() {
        val sb = StringBuilder(); val ruins = StringBuilder()
        telas.forEach { (cls, aba) ->
            BinderVigia.colher(); BinderVigia.ligado = true
            val nome = "${cls.simpleName}${aba?.let { " aba $it" } ?: ""}"
            runCatching { UsoVigiado.vigiar(cls, dados = true, listOf(D, D, U), extras = { i -> aba?.let { i.putExtra(ConfigLauncherActivity.EXTRA_ABA, it) } }) }
                .onFailure { sb.append("$nome: NÃO ABRIU ${it.javaClass.simpleName}: ${it.message?.take(120)}\n") }
            BinderVigia.ligado = false
            BinderVigia.colher().entries.sortedByDescending { it.value }.forEach { (k, n) ->
                sb.append("$nome: ${n}x $k\n")
                if (proibidas.any { k.startsWith(it) }) ruins.append("$nome: ${n}x $k\n")
            }
        }
        println("chamadas ao sistema na thread da tela:\n$sb")
        assertTrue("chamada sem cache ao system_server na thread da tela ao abrir (mova para a fila de fundo da tela):\n$ruins", ruins.isEmpty())
    }

    /** O vigia ainda enxerga: a mesma busca que a aba Aparência fazia, agora chamada na thread da tela de propósito. */
    @Test fun vigiaEnxerga() {
        BinderVigia.colher(); BinderVigia.ligado = true
        br.paulo.tvlauncher.home.PacoteIcones.deFora(org.robolectric.RuntimeEnvironment.getApplication())
        BinderVigia.ligado = false
        assertTrue(BinderVigia.colher().keys.any { it.startsWith("queryIntentActivities") })
    }

    /** "Tem entrada HDMI?" é perguntado ao sistema depois do 1º quadro da HOME, não na 1ª aba das Configurações. */
    @Test fun entradasAquecidasDepoisDoPrimeiroQuadro() {
        val corpo = CodeSource.file("LauncherApp.kt").readText().substringAfter("private fun ligarDepoisDaHome()").substringBefore("\n    }\n")
        assertTrue("LauncherApp.ligarDepoisDaHome não chama EntradasTv.aquecer", "EntradasTv.aquecer(this)" in corpo)
    }
}
