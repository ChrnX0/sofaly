package br.paulo.tvlauncher.telas

import android.app.Activity
import androidx.test.platform.app.InstrumentationRegistry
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
 * Tela fechada sai da memória (caça de vazamento, 03/12/2026). Cada tela abre, fecha, as tarefas em fundo terminam e o
 * coletor roda: a tela tem de ter sumido. Se ficar, a falha diz quem segura (busca a partir das raízes estáticas das
 * nossas classes, do Looper, do Choreographer e do app). Foi assim que o Rádio e os Podcasts apareceram presos só
 * enquanto a busca em fundo não acaba (o runOnUiThread dela segura a tela por alguns segundos): por isso a espera.
 *
 * A HOME (MainActivity) fica de fora: no Robolectric quem a segura são duas guardas do próprio Robolectric
 * (ShadowPendingIntent.createdIntents e ShadowConnectivityManager.historicallyRegisteredCallbacks; achadas com o Shark
 * em 04/12/2026), que esta busca não alcança. A HOME tem o teste dela: HomeRecriadaSoltaTest. Na TV quem diz é o
 * `EXTRAS --es o vazamentos` (LeakWatch) e o retrato lido pelo RetratoVazamentosTest. Só roda com -Ptelas.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
@Suppress("UNCHECKED_CAST")
class TelaFechadaSoltaTest {
    private fun esperar(ms: Long) = ShadowLooper.idleMainLooper(ms, TimeUnit.MILLISECONDS)

    private fun abrirEFechar(cls: Class<out Activity>): WeakReference<Activity> {
        val c = Robolectric.buildActivity(cls).setup()
        esperar(1500)
        val ref = WeakReference<Activity>(c.get())
        c.pause().stop().destroy()
        esperar(1500)
        return ref
    }

    @Test fun telaFechadaSaiDaMemoria() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        br.paulo.tvlauncher.home.SplashOverlay.setEnabled(RuntimeEnvironment.getApplication(), false)
        val telas = listOf<Class<out Activity>>(
            Activity::class.java,   // controle: uma tela vazia tem de sumir, senão o teste não prova nada
            br.paulo.tvlauncher.ConfigLauncherActivity::class.java, br.paulo.tvlauncher.RadioActivity::class.java,
            br.paulo.tvlauncher.FilmesActivity::class.java, br.paulo.tvlauncher.SeriesActivity::class.java,
            br.paulo.tvlauncher.PrevisaoActivity::class.java, br.paulo.tvlauncher.BuscaActivity::class.java,
            br.paulo.tvlauncher.AlarmesActivity::class.java, br.paulo.tvlauncher.JogosActivity::class.java,
            Class.forName("br.paulo.tvlauncher.PodcastsActivity") as Class<out Activity>,
            Class.forName("br.paulo.tvlauncher.VodActivity") as Class<out Activity>,
        )
        val refs = telas.map { it.simpleName to abrirEFechar(it) }
        repeat(30) { esperar(1000); Thread.sleep(500) }   // tarefas em fundo terminam e o que elas postaram roda
        // Uma busca de rede que demora mais (CI, #1447 de 04/12/2026: o Rádio preso, "não achei caminho" porque quem o
        // segura é a pilha da thread do Fundo, que a busca por campos não enxerga) ainda segura a tela pelo runOnUiThread:
        // espera o Fundo esvaziar, com teto, e diz quais tarefas seguiam vivas se ainda assim falhar.
        val ate = System.currentTimeMillis() + 120_000
        while (emFundo().isNotEmpty() && System.currentTimeMillis() < ate) { esperar(500); Thread.sleep(500) }
        esperar(1000)
        repeat(4) { System.gc(); System.runFinalization(); esperar(200); Thread.sleep(100) }
        val presas = refs.mapNotNull { (n, r) -> r.get()?.let { n to it } }
        assertTrue("Telas fechadas ainda na memória (tarefas do Fundo vivas: ${emFundo()}):\n" +
            presas.joinToString("\n") { (n, a) -> "$n:\n" + caminho(a) }, presas.isEmpty())
    }

    /** As tarefas do [br.paulo.tvlauncher.Fundo] ainda rodando (pelo nome da coroutine). */
    private fun emFundo(): List<String> = br.paulo.tvlauncher.Fundo.escopo.coroutineContext[kotlinx.coroutines.Job]!!.children
        .filter { it.isActive }.map { (it as? kotlinx.coroutines.CoroutineScope)?.coroutineContext?.get(kotlinx.coroutines.CoroutineName)?.name ?: "?" }.toList()

    /** Busca em largura das raízes estáticas das nossas classes, do Looper e das threads vivas até [alvo]. */
    private fun caminho(alvo: Any): String {
        val cl = javaClass.classLoader!!
        val raizes = ArrayList<Pair<String, Any>>()
        val dirs = listOf("app", "core", "modules/adb", "modules/lending", "modules/listen", "modules/media", "modules/privilege",
            "modules/system", "modules/ui", "modules/weather").map { java.io.File(System.getProperty("user.dir")).let { d -> java.io.File(if (d.name == "app") d.parentFile else d, "$it/build/tmp/kotlin-classes/release") } }
        for (d in dirs) if (d.exists()) d.walkTopDown().filter { it.isFile && it.name.endsWith(".class") }.forEach { f ->
            val nome = f.relativeTo(d).path.removeSuffix(".class").replace('/', '.')
            val c = runCatching { Class.forName(nome, false, cl) }.getOrNull() ?: return@forEach
            for (fl in runCatching { c.declaredFields }.getOrDefault(emptyArray())) {
                if (!java.lang.reflect.Modifier.isStatic(fl.modifiers) || fl.type.isPrimitive) continue
                val v = runCatching { fl.isAccessible = true; fl.get(null) }.getOrNull() ?: continue
                raizes += "${c.name}.${fl.name}" to v
            }
        }
        for (nome in listOf("android.os.Looper", "android.app.ActivityThread", "org.robolectric.RuntimeEnvironment")) {
            val c = runCatching { Class.forName(nome, true, cl) }.getOrNull() ?: continue
            for (fl in c.declaredFields) if (java.lang.reflect.Modifier.isStatic(fl.modifiers) && !fl.type.isPrimitive)
                runCatching { fl.isAccessible = true; fl.get(null) }.getOrNull()?.let { raizes += "$nome.${fl.name}" to it }
        }
        for (t in Thread.getAllStackTraces().keys) raizes += "thread ${t.name}" to t
        raizes += "app" to RuntimeEnvironment.getApplication()
        raizes += "Choreographer.getInstance()" to android.view.Choreographer.getInstance()
        runCatching { Class.forName("android.animation.AnimationHandler", true, cl).getMethod("getInstance").invoke(null) }.getOrNull()?.let { raizes += "AnimationHandler.getInstance()" to it }
        android.os.Looper.myQueue().let { raizes += "Looper.myQueue()" to it }
        for (nome in listOf("org.robolectric.shadows.ShadowInstrumentation", "org.robolectric.shadows.ShadowApplication",
                "org.robolectric.shadows.ShadowLooper", "org.robolectric.shadows.ShadowPausedLooper", "android.app.ActivityThread",
                "org.robolectric.android.internal.AndroidTestEnvironment", "android.view.WindowManagerGlobal",
                "android.view.ViewRootImpl", "android.view.Choreographer", "android.animation.AnimationHandler")) {
            val c = runCatching { Class.forName(nome, true, cl) }.getOrNull() ?: continue
            for (fl in c.declaredFields) if (java.lang.reflect.Modifier.isStatic(fl.modifiers) && !fl.type.isPrimitive)
                runCatching { fl.isAccessible = true; fl.get(null) }.getOrNull()?.let { raizes += "$nome.${fl.name}" to it }
        }
        runCatching { org.robolectric.shadow.api.Shadow.extract<Any>(RuntimeEnvironment.getApplication()) }.getOrNull()?.let { raizes += "shadowApp" to it }
        val pai = java.util.IdentityHashMap<Any, Pair<Any?, String>>()
        val fila = ArrayDeque<Any>()
        for ((n, v) in raizes) if (!pai.containsKey(v)) { pai[v] = null to n; fila.add(v) }
        var achou = false
        while (fila.isNotEmpty() && pai.size < 3_000_000) {
            val o = fila.removeFirst()
            if (o === alvo) { achou = true; break }
            val filhos = ArrayList<Pair<String, Any>>()
            val k = o.javaClass
            if (k.isArray) { if (!k.componentType.isPrimitive) (o as Array<*>).forEachIndexed { i, x -> if (x != null) filhos += "[$i]" to x } }
            else if (o.javaClass.name == "java.lang.ref.Finalizer") Unit
            else if (o is java.util.WeakHashMap<*, *>) runCatching { o.values.toList() }.getOrDefault(emptyList()).forEachIndexed { i, v -> if (v != null) filhos += "{valor fraco $i}" to v }
            else if (o.javaClass.name == "java.util.Collections\$SetFromMap") Unit   // em geral sobre WeakHashMap (fraco)
            else if (o is Map<*, *>) runCatching { o.entries.map { it.key to it.value } }.getOrDefault(emptyList()).forEachIndexed { i, (k, v) ->
                k?.let { filhos += "{chave $i}" to it }; v?.let { filhos += "{${k?.javaClass?.simpleName}}" to it } }
            else if (o is Collection<*> && o.javaClass.name.startsWith("java.")) runCatching { o.toList() }.getOrDefault(emptyList()).forEachIndexed { i, x -> if (x != null) filhos += "[$i]" to x }
            else if (o is ThreadLocal<*>) Unit
            else if (o !is Class<*> && o !is String) {
                var c: Class<*>? = k
                while (c != null) {
                    for (fl in c.declaredFields) {
                        if (java.lang.reflect.Modifier.isStatic(fl.modifiers) || fl.type.isPrimitive) continue
                        if (c == java.lang.ref.Reference::class.java && (fl.name == "referent" || fl.name == "discovered" || fl.name == "next")) continue
                        val v = runCatching { fl.isAccessible = true; fl.get(o) }.getOrNull() ?: continue
                        filhos += "${c.simpleName}.${fl.name}" to v
                    }
                    c = c.superclass
                }
            }
            for ((n, v) in filhos) if (!pai.containsKey(v)) { pai[v] = o to n; fila.add(v) }
        }
        if (!achou) return "  (não achei caminho; visitados ${pai.size})"
        val passos = ArrayList<String>()
        var x: Any? = alvo
        while (x != null) {
            val (p, n) = pai[x]!!
            val extra = if (x is android.os.Message) " (alvo=${x.target?.javaClass?.name} daqui a ${x.`when` - android.os.SystemClock.uptimeMillis()} ms)" else ""
            passos += "  $n -> ${x.javaClass.name}$extra"; x = p
        }
        return passos.reversed().joinToString("\n")
    }
}
