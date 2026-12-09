package br.paulo.tvlauncher.telas

import android.app.Activity
import android.content.pm.PackageManager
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
import java.lang.ref.WeakReference
import java.util.concurrent.TimeUnit

/**
 * Toda tela do manifesto abre e fecha [VEZES] vezes seguidas e sai da memória (caça de vazamento e de ANR, 09/12/2026).
 * O TelaFechadaSoltaTest cobre 11 telas, uma vez cada; aqui são todas as que abrem sem dados, várias vezes, porque um
 * ouvinte que se acumula (registrado a cada onCreate e tirado só no último) só aparece na 2ª abertura. Ao mesmo tempo o
 * [VigiaDisco] anota disco e rede pedidos pelo nosso código na thread da tela (o StrictMode só vê isso num build debug,
 * na TV), e cada abertura tem o tempo da thread da tela medido: acima de [LENTA_MS] entra no relatório (não falha: o
 * Robolectric não tem a velocidade da TV, serve para achar a mais pesada).
 *
 * A HOME fica de fora (HomeRecriadaSoltaTest; no Robolectric as guardas dele a seguram). Uma tela que fecha sozinha no
 * onCreate sem dados não prende nada e é pulada. Só roda com -Ptelas.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class TodaTelaSoltaTest {
    companion object {
        const val VEZES = 3
        const val LENTA_MS = 700L
        val FORA = mapOf(
            "MainActivity" to "é a HOME: HomeRecriadaSoltaTest (as guardas do Robolectric a seguram)",
        )
    }

    private val app get() = RuntimeEnvironment.getApplication()

    @After fun limpa() { VigiaDisco.desligar(); Extras.prefs(app).edit().clear().commit() }

    private fun esperar(ms: Long) = ShadowLooper.idleMainLooper(ms, TimeUnit.MILLISECONDS)

    @Test fun todaTelaAbreFechaESaiDaMemoria() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        br.paulo.tvlauncher.home.SplashOverlay.setEnabled(app, false)
        System.setProperty("https.proxyHost", "127.0.0.1"); System.setProperty("https.proxyPort", "9")
        @Suppress("DEPRECATION")
        val telas = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_ACTIVITIES).activities.orEmpty()
            .map { (it.targetActivity ?: it.name).removePrefix("${AppIdentity.NAMESPACE}.") }
            .filter { !it.contains('.') && it !in FORA }
            .distinct().sorted()
        assertTrue("telas no manifesto: ${telas.size}", telas.size > 60)

        val refs = ArrayList<Pair<String, WeakReference<Activity>>>()
        val quedas = ArrayList<String>()
        val lentas = ArrayList<String>()
        val disco = LinkedHashMap<String, Map<String, String>>()
        val commits = LinkedHashMap<String, Map<String, String>>()
        var testadas = 0
        val v = VigiaDisco.ligar()
        for (nome in telas) {
            val cls = Class.forName("${AppIdentity.NAMESPACE}.$nome").asSubclass(Activity::class.java)
            var abriu = false
            for (vez in 1..VEZES) {
                val t0 = System.nanoTime()
                val c = try { Robolectric.buildActivity(cls).setup() }
                catch (t: Throwable) { quedas += "$nome (abrir $vez): ${t.javaClass.simpleName}: ${t.message?.take(120)}"; break }
                val ms = (System.nanoTime() - t0) / 1_000_000
                if (vez > 1 && ms > LENTA_MS) lentas += "$nome: ${ms} ms na thread da tela (abertura $vez)"
                esperar(400)
                val a = c.get()
                if (a.isFinishing && vez == 1 && !abriu) { runCatching { c.pause().stop().destroy() }; break }
                abriu = true
                refs += "$nome#$vez" to WeakReference(a)
                try { c.pause().stop().destroy() } catch (t: Throwable) { quedas += "$nome (fechar $vez): ${t.javaClass.simpleName}: ${t.message?.take(120)}" }
                esperar(200)
            }
            if (abriu) testadas++
            v.colher().let { m -> VigiaDisco.naoPermitidos(m).takeIf { it.isNotEmpty() }?.let { disco[nome] = it } }
            if (v.commits.isNotEmpty()) { commits[nome] = HashMap(v.commits); v.commits.clear() }
        }
        VigiaDisco.desligar()
        println("TodaTelaSolta: $testadas telas abertas $VEZES vezes de ${telas.size}")

        repeat(20) { esperar(1000); Thread.sleep(300) }   // tarefas em fundo terminam e o que elas postaram roda
        val ate = System.currentTimeMillis() + 120_000
        while (emFundo().isNotEmpty() && System.currentTimeMillis() < ate) { esperar(500); Thread.sleep(500) }
        esperar(1000)
        QuemSegura.limparGuardasDoRobolectric()
        soltarVigiasDeArquivo()
        esquecerCaixasFechadas()
        tirarFadesDeRolagem()
        repeat(4) { System.gc(); System.runFinalization(); esperar(200); Thread.sleep(100) }
        val presas = refs.filter { it.second.get() != null }.map { it.first }
        val classesPresas = presas.map { it.substringBefore('#') }.distinct()
        val porQue = classesPresas.take(4).joinToString("\n") { n -> "$n:\n" + QuemSegura.relatorio("${AppIdentity.NAMESPACE}.$n") }

        println("TodaTelaSolta lentas:\n" + lentas.joinToString("\n"))
        println("TodaTelaSolta quedas:\n" + quedas.joinToString("\n"))
        println("TodaTelaSolta disco:\n" + disco.entries.joinToString("\n") { "${it.key}:\n" + VigiaDisco.relato(it.value) })
        println("TodaTelaSolta commits:\n" + commits.entries.joinToString("\n") { "${it.key}: ${it.value}" })
        println("TodaTelaSolta presas: $presas\n$porQue")
        assertTrue("telas testadas: $testadas", testadas > 60)
        assertTrue("Telas fechadas ainda na memória (Fundo vivo: ${emFundo()}): $presas\n$porQue", presas.isEmpty())
        assertTrue("Quedas ao abrir ou fechar:\n" + quedas.joinToString("\n"), quedas.isEmpty())
        assertTrue("commit() de preferências na thread da tela (use apply ou Fundo):\n" +
            commits.entries.joinToString("\n") { "${it.key}: ${it.value}" }, commits.isEmpty())
        assertTrue("Disco/rede na thread da tela (leve para Fundo.rodar ou ponha em VigiaDisco.PERMITIDOS com o motivo):\n" +
            disco.entries.joinToString("\n") { "${it.key}:\n" + VigiaDisco.relato(it.value) }, disco.isEmpty())
    }

    private fun emFundo(): List<String> = br.paulo.tvlauncher.Fundo.escopo.coroutineContext[kotlinx.coroutines.Job]!!.children
        .filter { it.isActive }.map { (it as? kotlinx.coroutines.CoroutineScope)?.coroutineContext?.get(kotlinx.coroutines.CoroutineName)?.name ?: "?" }.toList()

    /**
     * O ShadowFileObserver do Robolectric deixa a thread do WatchService presa em take() depois do stopWatching(), e ela
     * segura o FileObserver (e a tela dona dele: BrowserActivity, que já para o vigia no onDestroy). No Android de verdade
     * o stopWatching solta tudo, então aqui a thread é interrompida antes da coleta.
     */
    private fun soltarVigiasDeArquivo() {
        Thread.getAllStackTraces().forEach { (t, pilha) ->
            if (pilha.any { it.className.contains("ShadowFileObserver") }) t.interrupt()
        }
        Thread.sleep(200)
    }

    /**
     * O ShadowDialog guarda toda caixa que já abriu, mesmo depois do dismiss(). Só as fechadas saem da lista: uma caixa
     * que a tela esqueceu aberta continua lá e segura a tela, como seguraria a janela no Android.
     */
    private fun esquecerCaixasFechadas() {
        val f = org.robolectric.shadows.ShadowDialog::class.java.getDeclaredField("shownDialogs").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        (f.get(null) as MutableList<android.app.Dialog>).removeAll { !it.isShowing }
        // E a última aberta (latestDialog), se já fechou.
        val ultima = org.robolectric.shadows.ShadowDialog::class.java.getDeclaredField("latestDialog").apply { isAccessible = true }
        val sombra = ultima.get(null) ?: return
        val real = sombra.javaClass.getDeclaredField("realDialog").apply { isAccessible = true }.get(sombra) as? android.app.Dialog
        if (real?.isShowing != true) ultima.set(null, null)
    }

    /**
     * Ao rolar, a View agenda o esmaecer da barra de rolagem (View.ScrollabilityCache) para "daqui a pouco" no relógio de
     * animação. Na CI esse relógio do Robolectric ficou à frente do relógio da fila (o mesmo processo já rodou outras
     * telas), a mensagem nunca venceu e segurou a ScrollView e a tela (AjudaActivity, CalendarioActivity...). No Android a
     * mensagem roda em ~1 s e solta tudo; aqui ela sai da fila antes da coleta.
     */
    private fun tirarFadesDeRolagem() {
        val fila = android.os.Looper.getMainLooper().queue
        val cabeca = android.os.MessageQueue::class.java.getDeclaredField("mMessages").apply { isAccessible = true }
        val prox = android.os.Message::class.java.getDeclaredField("next").apply { isAccessible = true }
        val alvo = android.os.Message::class.java.getDeclaredField("target").apply { isAccessible = true }
        val tarefa = android.os.Message::class.java.getDeclaredField("callback").apply { isAccessible = true }
        val tirar = mutableListOf<Pair<android.os.Handler, Runnable>>()
        synchronized(fila) {
            var m = cabeca.get(fila) as android.os.Message?
            while (m != null) {
                val r = tarefa.get(m) as Runnable?
                val h = alvo.get(m) as android.os.Handler?
                if (r != null && h != null && r.javaClass.name == "android.view.View\$ScrollabilityCache") tirar += h to r
                m = prox.get(m) as android.os.Message?
            }
        }
        tirar.forEach { (h, r) -> h.removeCallbacks(r) }
    }
}
