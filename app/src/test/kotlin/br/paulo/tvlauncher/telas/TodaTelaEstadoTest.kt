package br.paulo.tvlauncher.telas

import android.app.Activity
import android.content.ComponentCallbacks2
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Parcel
import android.view.View
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.AppIdentity
import br.paulo.tvlauncher.settings.Extras
import org.junit.After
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
import java.util.concurrent.TimeUnit

/**
 * Toda tela do manifesto aguenta o que o Android faz com uma tela em segundo plano (09/12/2026):
 * 1. falta de memória: onTrimMemory em todos os níveis, na tela e no app;
 * 2. recriação (girar, idioma, tema): recreate();
 * 3. processo morto: o estado salvo passa por um Parcel (como o sistema guarda) e volta numa tela NOVA.
 * Em cada passo a tela não pode cair nem fechar sozinha, e o "ponto" (texto da view em foco) deve voltar igual.
 * Queda, tela que fecha sozinha e ponto perdido falham o teste.
 * As telas que fecham sem um pedido/convite/fila abrem com dados de exemplo ([TodaTelaEstadoDados]); as que não dá para
 * abrir aqui têm o porquê em [TodaTelaEstadoDados.SEM_TESTE]. A HOME fica de fora (HomeRecriadaSoltaTest). Só roda com -Ptelas.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class TodaTelaEstadoTest {
    companion object {
        const val DESCER = 3
        val FORA = mapOf(
            "MainActivity" to "é a HOME: HomeRecriadaSoltaTest",
        )
        val NIVEIS = intArrayOf(
            ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE, ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW,
            ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL, ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN,
            ComponentCallbacks2.TRIM_MEMORY_BACKGROUND, ComponentCallbacks2.TRIM_MEMORY_MODERATE,
            ComponentCallbacks2.TRIM_MEMORY_COMPLETE,
        )
    }

    private val app get() = RuntimeEnvironment.getApplication()

    @After fun limpa() { Extras.prefs(app).edit().clear().commit() }

    private fun esperar(ms: Long) = ShadowLooper.idleMainLooper(ms, TimeUnit.MILLISECONDS)

    /** O "ponto" onde a pessoa estava: o texto (ou descrição) da view em foco e o id dela. */
    private fun ponto(a: Activity): String {
        val f: View = a.window?.decorView?.findFocus() ?: return "-"
        val txt = (f as? android.widget.TextView)?.text?.toString()?.takeIf { it.isNotBlank() }
            ?: f.contentDescription?.toString()
            ?: (f as? android.view.ViewGroup)?.let { g -> (0 until g.childCount).map { g.getChildAt(it) }
                .filterIsInstance<android.widget.TextView>().firstOrNull { it.text.isNotBlank() }?.text?.toString() }
            ?: ""
        return txt.take(60)
    }

    /**
     * Perdeu o lugar? Não conta: sem foco antes ("-"), item que ainda carregava, ou o mesmo item que ganhou detalhe
     * com os dados ("Wi-Fi" → "Wi-Fi, Conectar" no Painel rápido).
     */
    private fun perdeu(antes: String, depois: String): Boolean =
        antes.isNotBlank() && antes != "-" && !antes.contains("Carregando") && !antes.contains("Loading") &&
            depois != antes && !depois.startsWith(antes)

    /** O sistema guarda o estado num Parcel: o que não é Parcelable/Serializable cai aqui, como cairia na TV. */
    private fun peloParcel(b: Bundle): Bundle {
        val p = Parcel.obtain()
        try {
            p.writeBundle(b)
            p.setDataPosition(0)
            return p.readBundle(app.classLoader)!!
        } finally { p.recycle() }
    }

    @Test fun todaTelaAguentaMemoriaRecriacaoEProcessoMorto() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        br.paulo.tvlauncher.home.SplashOverlay.setEnabled(app, false)
        System.setProperty("https.proxyHost", "127.0.0.1"); System.setProperty("https.proxyPort", "9")
        @Suppress("DEPRECATION")
        val telas = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_ACTIVITIES).activities.orEmpty()
            .map { (it.targetActivity ?: it.name).removePrefix("${AppIdentity.NAMESPACE}.") }
            .filter { !it.contains('.') && it !in FORA && it !in TodaTelaEstadoDados.SEM_TESTE }
            .distinct().sorted()

        TodaTelaEstadoDados.instalarApps(app)
        val quedas = ArrayList<String>()
        val fecharam = ArrayList<String>()
        val pontos = ArrayList<String>()
        val semDados = ArrayList<String>()
        var testadas = 0
        for (nome in telas) try {
            val cls = Class.forName("${AppIdentity.NAMESPACE}.$nome").asSubclass(Activity::class.java)
            // As telas que fecham sem um pedido/convite/fila ganham os dados de exemplo (TodaTelaEstadoDados).
            val pedido = TodaTelaEstadoDados.preparar(app, nome, cls)
            val c = try { (if (pedido != null) Robolectric.buildActivity(cls, pedido) else Robolectric.buildActivity(cls)).setup() }
            catch (t: Throwable) { quedas += "$nome (abrir): ${t.javaClass.simpleName}: ${t.message?.take(140)}"; continue }
            esperar(400)
            if (c.get().isFinishing) { semDados += nome; runCatching { c.pause().stop().destroy() }; continue }
            testadas++
            val etapa = { e: String, bloco: () -> Unit ->
                try { bloco(); esperar(300); true }
                catch (t: Throwable) {
                    val onde = t.stackTrace.firstOrNull { it.className.startsWith(AppIdentity.NAMESPACE) }
                    quedas += "$nome ($e): ${t.javaClass.simpleName}: ${t.message?.take(140)} @ $onde"; false
                }
            }
            // 1. Falta de memória, com a tela na frente e depois em segundo plano.
            if (!etapa("onTrimMemory na frente") { NIVEIS.take(3).forEach { c.get().onTrimMemory(it); app.onTrimMemory(it) } }) continue
            if (!etapa("onLowMemory") { c.get().onLowMemory(); app.onLowMemory() }) continue
            // 2. A pessoa desce [DESCER] itens (o ponto deixa de ser o primeiro, que volta "de graça") e a tela é recriada.
            repeat(DESCER) {
                c.get().dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_DPAD_DOWN))
                c.get().dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_DPAD_DOWN))
                esperar(150)
            }
            val antes = ponto(c.get())
            if (!etapa("recriar") { c.recreate() }) continue
            if (c.get().isFinishing) { fecharam += "$nome: fechou sozinha depois de recriar"; runCatching { c.pause().stop().destroy() }; continue }
            // Lista de fundo: espera enquanto não há foco ou o foco ainda não voltou ao ponto (a linha chega de uma thread de
            // fundo e o FocusMemory a procura por até 3 s; o relógio do teste anda sem esperar a thread: Diagnóstico, 09/12/2026).
            repeat(10) { if (!c.get().isFinishing && ponto(c.get()).let { it == "-" || perdeu(antes, it) }) { Thread.sleep(30); esperar(100) } }
            val depoisRecriar = ponto(c.get())
            if (perdeu(antes, depoisRecriar)) pontos += "$nome (recriar): '$antes' → '$depoisRecriar'"
            // 3. Segundo plano + processo morto.
            val intent = c.get().intent
            val salvo = Bundle()
            if (!etapa("pausar e salvar") { c.pause(); c.saveInstanceState(salvo); c.stop() }) continue
            if (!etapa("onTrimMemory em segundo plano") { NIVEIS.drop(3).forEach { c.get().onTrimMemory(it); app.onTrimMemory(it) } }) continue
            runCatching { c.destroy() }
            val volta = try { peloParcel(salvo) } catch (t: Throwable) {
                quedas += "$nome (estado salvo não passa pelo Parcel): ${t.javaClass.simpleName}: ${t.message?.take(140)}"; continue
            }
            val c2 = try {
                Robolectric.buildActivity(cls, intent).create(volta).start().restoreInstanceState(volta).postCreate(volta).resume().visible()
            } catch (t: Throwable) {
                val onde = t.stackTrace.firstOrNull { it.className.startsWith(AppIdentity.NAMESPACE) }
                quedas += "$nome (voltar com o estado salvo): ${t.javaClass.simpleName}: ${t.message?.take(140)} @ $onde"; continue
            }
            esperar(400)
            // A lista vem de uma thread de fundo (Fundo.rodar): dá a ela o tempo que teria na TV antes de julgar.
            repeat(10) { if (!c2.get().isFinishing && ponto(c2.get()).let { it == "-" || perdeu(antes, it) }) { Thread.sleep(30); esperar(100) } }
            if (c2.get().isFinishing) {
                if (nome !in TodaTelaEstadoDados.FECHA_COM_O_PROCESSO) fecharam += "$nome: fechou sozinha ao voltar do processo morto"
            }
            else {
                val depoisMorte = ponto(c2.get())
                if (perdeu(antes, depoisMorte)) pontos += "$nome (processo morto): '$antes' → '$depoisMorte'"
            }
            runCatching { c2.pause().stop().destroy() }
            esperar(200)
        } finally { TodaTelaEstadoDados.limpar() }
        println("TodaTelaEstado: $testadas de ${telas.size}")
        println("TodaTelaEstado sem dados: " + semDados.joinToString(", "))
        println("TodaTelaEstado quedas:\n" + quedas.joinToString("\n"))
        println("TodaTelaEstado fecharam:\n" + fecharam.joinToString("\n"))
        println("TodaTelaEstado pontos:\n" + pontos.joinToString("\n"))
        assertTrue("Quedas:\n" + quedas.joinToString("\n"), quedas.isEmpty())
        assertTrue("Telas que fecharam sozinhas:\n" + fecharam.joinToString("\n"), fecharam.isEmpty())
        assertTrue("Telas que perderam o lugar:\n" + pontos.joinToString("\n"), pontos.isEmpty())
        // Toda tela é testada ou tem o porquê escrito em TodaTelaEstadoDados.SEM_TESTE.
        assertTrue("Telas que fecharam sem dados de exemplo (pôr em TodaTelaEstadoDados):\n" + semDados.joinToString("\n"), semDados.isEmpty())
        assertTrue("telas testadas: $testadas", testadas > 80)
    }
}
