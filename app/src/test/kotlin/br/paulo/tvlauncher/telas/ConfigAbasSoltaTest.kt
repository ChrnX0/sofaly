package br.paulo.tvlauncher.telas

import android.app.Activity
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.ConfigLauncherActivity
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.lang.ref.WeakReference
import java.util.concurrent.TimeUnit

/**
 * As Configurações ficam presas na memória da Sala (04/12/2026), mas o TelaFechadaSoltaTest só abre a primeira aba e fecha.
 * Quem mexe nas Configurações passa por várias abas, e cada aba monta as suas linhas (e o que elas ligam). Aqui a tela
 * abre, passa por TODAS as abas, fecha, e tem de sair da memória; se ficar, a falha diz quem segura. Só roda com -Ptelas.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class ConfigAbasSoltaTest {
    private fun esperar(ms: Long) = ShadowLooper.idleMainLooper(ms, TimeUnit.MILLISECONDS)

    @Test fun configuracoesDepoisDeTodasAsAbasSaemDaMemoria() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        br.paulo.tvlauncher.home.SplashOverlay.setEnabled(RuntimeEnvironment.getApplication(), false)
        val ref = abrirTodasAsAbasEFechar()   // numa função à parte: nenhuma variável local do teste segura a tela
        repeat(30) { esperar(1000); Thread.sleep(500) }   // tarefas em fundo terminam e o que elas postaram roda
        QuemSegura.limparGuardasDoRobolectric()
        repeat(4) { System.gc(); System.runFinalization(); esperar(200); Thread.sleep(100) }
        if (ref.get() == null) return
        val caminho = QuemSegura.relatorio(ConfigLauncherActivity::class.java.name)
        // As threads vivas com código nosso na pilha: a "Java Local" do caminho é uma delas.
        val threads = Thread.getAllStackTraces().filter { (_, p) -> p.any { it.className.startsWith("br.paulo.tvlauncher") } }
            .entries.joinToString("\n\n") { (t, p) -> "${t.name} (${t.state})\n" + p.take(25).joinToString("\n") { "   at $it" } }
        throw AssertionError("Configurações fechadas, depois de passar por todas as abas, ainda na memória:\n$caminho\n\nThreads:\n$threads")
    }

    private fun abrirTodasAsAbasEFechar(): WeakReference<Activity> {
        val c = Robolectric.buildActivity(ConfigLauncherActivity::class.java).setup()
        esperar(1500)
        val a = c.get()
        // abas e mostrarAba são internal do :ui (nome no bytecode com sufixo do módulo): por reflexão.
        val metodos = ConfigLauncherActivity::class.java.declaredMethods
        // Nome exato (com ou sem o sufixo do módulo): "getAbas" também é o começo de getAbasAbertas (HashSet), e a ordem
        // de declaredMethods não é fixa; com prefixo o teste falhava às vezes com ClassCastException (#1454, 04/12/2026).
        val abas = metodos.first { (it.name == "getAbas" || it.name.startsWith("getAbas$")) && it.parameterCount == 0 }.apply { isAccessible = true }
        val mostrar = metodos.first { it.name.startsWith("mostrarAba") && it.parameterCount == 1 }.apply { isAccessible = true }
        val total = (abas.invoke(a) as List<*>).size
        assertTrue("há abas ($total)", total > 5)
        for (i in 0 until total) {
            a.abaAtual = i
            mostrar.invoke(a, i)
            esperar(800)
        }
        c.pause().stop().destroy()
        return WeakReference(a)
    }
}
