package br.paulo.tvlauncher.telas

import shark.AndroidReferenceMatchers
import shark.FilteringLeakingObjectFinder
import shark.HeapAnalyzer
import shark.HeapObject
import shark.HprofHeapGraph.Companion.openHeapGraph
import shark.OnAnalysisProgressListener
import java.io.File

/** Ajuda dos testes de vazamento de tela (HomeRecriadaSoltaTest, ConfigAbasSoltaTest; 04/12/2026). */
object QuemSegura {
    /**
     * Guardas que só existem no Robolectric: ShadowPendingIntent.createdIntents (o Context de todo PendingIntent criado) e
     * ShadowConnectivityManager.historicallyRegisteredCallbacks (todo NetworkCallback, mesmo já tirado). Sem limpar, seguram
     * a tela fechada e o teste não prova nada.
     */
    fun limparGuardasDoRobolectric() {
        for ((cls, campo) in listOf("org.robolectric.shadows.ShadowPendingIntent" to "createdIntents",
                "org.robolectric.shadows.ShadowConnectivityManager" to "historicallyRegisteredCallbacks")) {
            val f = Class.forName(cls).getDeclaredField(campo).apply { isAccessible = true }
            when (val v = f.get(null)) {
                is MutableCollection<*> -> v.clear()
                is MutableMap<*, *> -> v.clear()
                else -> error("$cls.$campo mudou de tipo (${v?.javaClass}): conferir a versão do Robolectric")
            }
        }
    }

    /** Heap dump da JVM + Shark: o caminho desde a raiz até cada tela da classe [classe] já destruída. */
    fun relatorio(classe: String): String {
        val f = File(System.getProperty("java.io.tmpdir"), "tela-presa-${System.nanoTime()}.hprof")
        try {
            // Por reflexão: o classpath dos testes é o android.jar, sem java.lang.management.
            val itf = Class.forName("com.sun.management.HotSpotDiagnosticMXBean")
            val mx = Class.forName("java.lang.management.ManagementFactory").getMethod("getPlatformMXBean", Class::class.java).invoke(null, itf)
            itf.getMethod("dumpHeap", String::class.java, Boolean::class.javaPrimitiveType).invoke(mx, f.path, true)
            val destruida = FilteringLeakingObjectFinder(listOf(FilteringLeakingObjectFinder.LeakingObjectFilter { o ->
                o is HeapObject.HeapInstance && o.instanceClassName == classe &&
                    o["android.app.Activity", "mDestroyed"]?.value?.asBoolean == true
            }))
            return f.openHeapGraph().use { g ->
                HeapAnalyzer(OnAnalysisProgressListener.NO_OP).analyze(f, g, destruida, AndroidReferenceMatchers.appDefaults,
                    computeRetainedHeapSize = false, objectInspectors = emptyList()).toString()
            }
        } catch (e: Throwable) {
            return "(não deu para analisar: $e; causa: ${(e as? java.lang.reflect.InvocationTargetException)?.targetException ?: e.cause})"
        } finally { f.delete() }
    }
}
