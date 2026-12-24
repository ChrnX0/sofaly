package br.paulo.tvlauncher

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.ResolveInfo
import br.paulo.tvlauncher.player.OnDemand
import br.paulo.tvlauncher.player.OnDemandTv
import java.lang.reflect.Proxy
import java.util.Collections
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/** Congelar sob demanda com várias threads (24/12/2026): a batida da rede recongela enquanto alguém marca ou abre um app. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
class OnDemandRaceTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    private val ocultos = Collections.synchronizedSet(HashSet<String>())
    @Volatile private var antesDeOcultar: (String) -> Unit = {}
    @Volatile private var aoOcultar: (String) -> Unit = {}

    @Before fun montar() {
        AppContext.app = ctx
        limpar(emptyList())
        TvOwner.owner = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(TvOwner.Owner::class.java)) { _, m, a ->
            when (m.name) {
                "isOwner" -> true
                "isHidden" -> a[1] in ocultos
                "hide" -> { if (a[2] == true) { antesDeOcultar(a[1] as String); ocultos.add(a[1] as String); aoOcultar(a[1] as String) } else ocultos.remove(a[1]); true }
                "toString" -> "dono de teste"
                "hashCode" -> 1
                "equals" -> false
                else -> if (m.returnType == Boolean::class.javaPrimitiveType) false else null
            }
        } as TvOwner.Owner
    }

    @After fun desmontar() { TvOwner.owner = null; limpar(emptyList()) }

    private fun limpar(l: List<OnDemand.Entry>) {
        ctx.getSharedPreferences("on_demand", 0).edit().putString("entries", OnDemand.toJson(l)).commit()
        OnDemandTv::class.java.getDeclaredField("cache").run { isAccessible = true; set(null, null) }
        OnDemandTv.entries(ctx)   // na memória, como com a HOME aberta
    }

    private fun instalar(pkg: String) {
        val pm = Shadows.shadowOf(ctx.packageManager)
        val ai = ApplicationInfo().apply { packageName = pkg; flags = ApplicationInfo.FLAG_INSTALLED }
        pm.installPackage(PackageInfo().apply { packageName = pkg; applicationInfo = ai })
        pm.addResolveInfoForIntent(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER).setPackage(pkg),
            ResolveInfo().apply { activityInfo = ActivityInfo().apply { packageName = pkg; name = "$pkg.Main"; applicationInfo = ai } })
    }

    /** Marca perdida = app congelado e fora da lista: some da tela inicial. */
    @Test fun appsMarcadosJuntosFicamTodosNaLista() {
        repeat(10) { volta ->
            val apps = (0 until 6).map { "app.v$volta.n$it" }.onEach { instalar(it) }
            val largada = CyclicBarrier(6)
            val ditos = Collections.synchronizedList(ArrayList<String?>())
            apps.map { p -> thread(isDaemon = true) { largada.await(10, TimeUnit.SECONDS); ditos += OnDemandTv.mark(ctx, p) } }.forEach { it.join(20_000) }
            assertEquals("volta $volta", List<String?>(6) { null }, ditos.toList())
            assertEquals("volta $volta: congelados sem card", emptyList<String>(), apps.filter { it in ocultos && !OnDemandTv.marked(ctx, it) })
        }
    }

    /** Congelar o 1º pode levar 20 s pelo shell; se nesse tempo a pessoa abre o 2º, ele não pode ser congelado na cara dela. */
    @Test fun appAbertoDuranteARecongelagemNaoECongelado() {
        val velho = System.currentTimeMillis() - 10 * 60_000L
        limpar(listOf(OnDemand.Entry("app.um", "Um", velho, velho), OnDemand.Entry("app.dois", "Dois", velho, velho)))
        aoOcultar = { if (it == "app.um") OnDemandTv.onWindow(ctx, "app.dois") }
        OnDemandTv.tick(ctx)
        val limite = System.currentTimeMillis() + 10_000
        while ("app.um" !in ocultos && System.currentTimeMillis() < limite) Thread.sleep(20)
        Thread.sleep(500)
        assertTrue("o primeiro tinha de recongelar", "app.um" in ocultos)
        assertFalse("congelou o app que acabou de ser aberto", "app.dois" in ocultos)
        assertEquals(0L, OnDemandTv.entries(ctx).first { it.pkg == "app.um" }.thawedAt)
    }

    /** O mesmo com "descongelar" no menu: fora da lista e congelado, o app sumiria da tela inicial. */
    @Test fun appDesmarcadoDuranteARecongelagemNaoECongelado() {
        val velho = System.currentTimeMillis() - 10 * 60_000L
        limpar(listOf(OnDemand.Entry("app.um", "Um", velho, velho), OnDemand.Entry("app.dois", "Dois", velho, velho)))
        aoOcultar = { if (it == "app.um") OnDemandTv.unmark(ctx, "app.dois") }
        OnDemandTv.tick(ctx)
        val limite = System.currentTimeMillis() + 10_000
        while ("app.um" !in ocultos && System.currentTimeMillis() < limite) Thread.sleep(20)
        Thread.sleep(500)
        assertFalse("congelado e fora da lista", "app.dois" in ocultos)
    }

    /** OK no app enquanto ELE congela: o abrir espera o congelar acabar e descongela, em vez de abrir e ser congelado. */
    @Test fun abrirEnquantoOMesmoAppCongelaDeixaEleAberto() {
        instalar("app.um")
        val velho = System.currentTimeMillis() - 10 * 60_000L
        limpar(listOf(OnDemand.Entry("app.um", "Um", velho, velho)))
        antesDeOcultar = { OnDemandTv.open(ctx, "app.um") {}; Thread.sleep(800) }   // o shell demora; a pessoa apertou OK
        OnDemandTv.tick(ctx)
        Thread.sleep(2_500)
        assertFalse("aberto e congelado", "app.um" in ocultos)
        assertTrue(OnDemandTv.entries(ctx).first().thawed)
    }
}
