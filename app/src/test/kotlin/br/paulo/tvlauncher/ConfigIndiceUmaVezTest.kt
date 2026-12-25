package br.paulo.tvlauncher

import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.home.ScreenStyle
import br.paulo.tvlauncher.privilege.Debloat
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.settings.BuscaAjustes
import br.paulo.tvlauncher.settings.ConfigGroups
import br.paulo.tvlauncher.settings.Extras
import br.paulo.tvlauncher.settings.ExtrasAbas
import br.paulo.tvlauncher.settings.Grupo
import br.paulo.tvlauncher.settings.abasDoGrupo
import br.paulo.tvlauncher.settings.abasNestaTv
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowLog
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/**
 * Configurações demorando a abrir (Sala, v515317, 24/12/2026: 1,0 a 1,8 s). A thread da tela montava o índice da busca, as
 * 9 abas fora da tela, duas vezes em cada abertura: para saber as abas de cada grupo e de novo quando a leitura da limpeza
 * chegava (cerca de 0,5 s cada). O índice é só da busca: nasce nela e uma vez.
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi", shadows = [br.paulo.tvlauncher.telas.FocoRealShadow::class])
class ConfigIndiceUmaVezTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @Before fun preparar() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        br.paulo.tvlauncher.home.SplashOverlay.setEnabled(app, false)
        ScreenStyle.set(app, ScreenStyle.GLASS)
        ShadowLog.clear()
    }

    private fun campo(nome: String) = ConfigLauncherActivity::class.java.getDeclaredField(nome).apply { isAccessible = true }

    @Suppress("UNCHECKED_CAST")
    private fun indice(a: ConfigLauncherActivity) = campo("indice").get(a) as List<BuscaAjustes.Entrada>?

    private fun vezesMontado() = ShadowLog.getLogs().count { it.msg?.startsWith("índice dos ajustes:") == true }

    private fun esperar(ms: Long = 1500) = ShadowLooper.idleMainLooper(ms, TimeUnit.MILLISECONDS)

    private fun todas(v: View, saida: MutableList<View> = ArrayList()): List<View> {
        saida += v
        if (v is ViewGroup) for (i in 0 until v.childCount) todas(v.getChildAt(i), saida)
        return saida
    }

    private fun textos(a: ConfigLauncherActivity) =
        todas(campo("conteudo").get(a) as View).filterIsInstance<TextView>().map { it.text.toString() }

    private fun abrir(): ConfigLauncherActivity {
        val a = Robolectric.buildActivity(ConfigLauncherActivity::class.java, Intent(app, ConfigLauncherActivity::class.java)).setup().get()
        esperar()
        assertTrue("deve estar no modo de grupos", a.modoGrupos)
        return a
    }

    private fun buscar(a: ConfigLauncherActivity, termo: String) {
        (campo("itemBusca").get(a) as View).performClick()
        esperar(300)
        todas(a.window.decorView).filterIsInstance<EditText>().first().apply { requestFocus(); setText(termo) }
        esperar(800)
    }

    @Test fun abrirEPassearPelosGruposNaoMontaOIndice() {
        val a = abrir()
        assertTrue("abrir a tela não pode montar o índice da busca", indice(a) == null)
        Grupo.entries.forEach { a.itensGrupo[it]!!.requestFocus(); esperar(); a.abrirGrupo(it); esperar() }
        assertEquals("só a busca monta o índice", 0, vezesMontado())
        a.finish()
    }

    /** A leitura da limpeza chega depois da 1ª busca: as linhas dos apps entram no índice e na lista, sem refazer o resto. */
    @Test fun aLimpezaQueChegaDepoisEntraSemRefazerOIndice() {
        val a = abrir()
        campo("limpezaLida").set(a, null)
        campo("lendoLimpeza").set(a, true)   // a leitura ainda está em andamento
        buscar(a, "telemetria zz")
        assertEquals("a 1ª busca monta o índice", 1, vezesMontado())
        val antes = indice(a)!!
        assertTrue("o app da limpeza ainda não foi lido", "Telemetria ZZ" !in textos(a))

        val item = Debloat.Item("com.exemplo.zz", "Telemetria ZZ", "nada")
        val classe = Class.forName("br.paulo.tvlauncher.settings.DadosLimpeza")
        val dados = classe.declaredConstructors.first { it.parameterCount == 7 }.apply { isAccessible = true }
            .newInstance(listOf(item), emptyList<Any>(), emptySet<String>(), emptyMap<String, String>(), 0, false, null)
        Class.forName("br.paulo.tvlauncher.settings.ConfigAdvancedTabKt")
            .getDeclaredMethod("guardarLimpeza", ConfigLauncherActivity::class.java, classe).apply { isAccessible = true }.invoke(null, a, dados)
        esperar()

        assertEquals("o índice não pode ser refeito", 1, vezesMontado())
        assertEquals("as linhas de antes, na mesma ordem", antes, indice(a)!!.take(antes.size))
        assertTrue("o app da limpeza entra no fim", "Telemetria ZZ" in indice(a)!!.drop(antes.size).map { it.titulo })
        assertTrue("a lista à vista ganha o app: ${textos(a)}", "Telemetria ZZ" in textos(a))
        a.finish()
    }

    /** A tabela das abas de cada grupo ([abasDoGrupo]) acompanha as linhas que as abas montam. */
    @Test fun aTabelaDasAbasTemTodasAsLinhas() {
        val doTitulo = HashMap<String, Grupo>()
        ConfigGroups.POR_TITULO.forEach { (nome, g) ->
            val id = app.resources.getIdentifier(nome, "string", app.packageName)
            if (id != 0) doTitulo.putIfAbsent(app.getString(id).trim(), g)
        }
        val a = abrir()
        buscar(a, "tempo")
        val fora = indice(a)!!.filter { !it.extras && it.aba != 7 }   // 7 = Ajuda: são assuntos do manual, não ajustes
            .mapNotNull { e -> doTitulo[e.titulo.trim()]?.takeIf { e.aba !in a.abasNestaTv(it) }?.let { "${e.titulo}: aba ${e.aba}, $it" } }
        assertEquals("linhas em aba que o grupo delas não monta: complete abasDoGrupo", emptyList<String>(), fora)
        a.finish()

        // As chaves dos Extras, também as que só aparecem com a casa configurada ou com entrada HDMI.
        val abaDe = mapOf(ExtrasAbas.Aba.APARENCIA to 0, ExtrasAbas.Aba.PARENTAL to 2, ExtrasAbas.Aba.ENERGIA to 3,
            ExtrasAbas.Aba.REMOTO to 5, ExtrasAbas.Aba.REDE to 8, ExtrasAbas.Aba.SISTEMA to 8)
        val chavesFora = Extras.Chave.entries.mapNotNull { k ->
            val aba = ExtrasAbas.MAPA[k.name]?.let { abaDe.getValue(it) } ?: return@mapNotNull null
            val g = ConfigGroups.grupoDaChave(k.name) ?: return@mapNotNull null
            if (aba in abasDoGrupo(g)) null else "${k.name}: aba $aba, $g"
        }
        assertEquals("chaves em aba que o grupo delas não monta: complete abasDoGrupo", emptyList<String>(), chavesFora)
    }

    /** Um assunto da Ajuda com o nome de um ajuste de Assistir não aparecia em nenhum dos dois grupos. */
    @Test fun assuntoDaAjudaComNomeDeAjusteFicaNaAjuda() {
        val a = abrir()
        a.abrirGrupo(Grupo.AJUDA)
        esperar()
        assertTrue(a.getString(R.string.sv_linha) in textos(a))
        a.abrirGrupo(Grupo.ASSISTIR)
        esperar()
        assertEquals(1, textos(a).count { it == a.getString(R.string.sv_linha) })
        a.finish()
    }
}
