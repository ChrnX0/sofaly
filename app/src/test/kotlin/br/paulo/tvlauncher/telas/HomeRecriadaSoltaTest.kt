package br.paulo.tvlauncher.telas

import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import shark.AndroidReferenceMatchers
import shark.FilteringLeakingObjectFinder
import shark.HeapAnalyzer
import shark.HeapObject
import shark.HprofHeapGraph.Companion.openHeapGraph
import shark.OnAnalysisProgressListener
import java.io.File
import java.lang.ref.WeakReference
import java.util.concurrent.TimeUnit

/**
 * A HOME recriada sai da memória (caça de vazamento, 04/12/2026). Na Sala, cada recriar() da HOME deixava a
 * MainActivity velha presa (11 presas, PSS 331 MB; correcoes-g.md). Aqui a HOME recria duas vezes, as tarefas em fundo
 * terminam e o coletor roda: as duas velhas têm de sumir. Se ficarem, o teste tira um heap dump da JVM e o Shark
 * (LeakCanary) mostra o caminho inteiro desde a raiz, inclusive JNI e threads; a busca por reflexão do
 * TelaFechadaSoltaTest não achava ninguém.
 *
 * O que o Shark achou da 1ª vez foram duas guardas que só existem no Robolectric: ShadowPendingIntent.createdIntents
 * (guarda o Context de todo PendingIntent criado) e ShadowConnectivityManager.historicallyRegisteredCallbacks (guarda
 * todo NetworkCallback já registrado, mesmo depois do unregister; o da HOME sai no onPause). Limpas as duas, a HOME
 * velha some. Ou seja: pelo lado Java a recriação solta a HOME, e o que a segura na TV é do Android de verdade
 * (serviço do sistema, binder, nativo), que o Robolectric não tem. Para esse: `EXTRAS --es o retrato` na TV e o
 * RetratoVazamentosTest. Só roda com -Ptelas.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class HomeRecriadaSoltaTest {
    private fun esperar(ms: Long) = ShadowLooper.idleMainLooper(ms, TimeUnit.MILLISECONDS)

    @Test fun homeRecriadaSaiDaMemoria() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        br.paulo.tvlauncher.home.SplashOverlay.setEnabled(RuntimeEnvironment.getApplication(), false)
        val c = Robolectric.buildActivity(MainActivity::class.java).setup()
        esperar(1500)
        val velhas = ArrayList<WeakReference<MainActivity>>()
        repeat(2) {
            velhas += WeakReference(c.get())
            c.recreate()
            esperar(1500)
        }
        repeat(20) { esperar(1000); Thread.sleep(300) }   // tarefas em fundo terminam e o que elas postaram roda
        // Guardas que só existem no Robolectric (ver acima): sem limpar, seguram a HOME velha e o teste não prova nada.
        for ((cls, campo) in listOf("org.robolectric.shadows.ShadowPendingIntent" to "createdIntents",
                "org.robolectric.shadows.ShadowConnectivityManager" to "historicallyRegisteredCallbacks")) {
            val f = Class.forName(cls).getDeclaredField(campo).apply { isAccessible = true }
            when (val v = f.get(null)) {
                is MutableCollection<*> -> v.clear()
                is MutableMap<*, *> -> v.clear()
                else -> error("$cls.$campo mudou de tipo (${v?.javaClass}): conferir a versão do Robolectric")
            }
        }
        repeat(4) { System.gc(); System.runFinalization(); esperar(200); Thread.sleep(100) }
        val presas = velhas.count { it.get() != null }
        assertEquals("HOMEs recriadas ainda na memória. Quem segura:\n" + (if (presas > 0) quemSegura() else ""), 0, presas)
        c.pause().stop().destroy()
    }

    /** Heap dump da JVM + Shark: o caminho desde a raiz até cada MainActivity destruída. */
    private fun quemSegura(): String {
        val f = File(System.getProperty("java.io.tmpdir"), "home-recriada-${System.nanoTime()}.hprof")
        try {
            // Por reflexão: o classpath dos testes é o android.jar, sem java.lang.management.
            val itf = Class.forName("com.sun.management.HotSpotDiagnosticMXBean")
            val mx = Class.forName("java.lang.management.ManagementFactory").getMethod("getPlatformMXBean", Class::class.java).invoke(null, itf)
            itf.getMethod("dumpHeap", String::class.java, Boolean::class.javaPrimitiveType).invoke(mx, f.path, true)
            val destruida = FilteringLeakingObjectFinder(listOf(FilteringLeakingObjectFinder.LeakingObjectFilter { o ->
                o is HeapObject.HeapInstance && o.instanceClassName == MainActivity::class.java.name &&
                    o["android.app.Activity", "mDestroyed"]?.value?.asBoolean == true
            }))
            return f.openHeapGraph().use { g ->
                HeapAnalyzer(OnAnalysisProgressListener.NO_OP).analyze(f, g, destruida, AndroidReferenceMatchers.appDefaults,
                    computeRetainedHeapSize = false, objectInspectors = emptyList()).toString()
            }
        } catch (e: Throwable) {
            return "(não deu para analisar: $e)"
        } finally { f.delete() }
    }
}
