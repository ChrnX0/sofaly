package br.paulo.tvlauncher

import android.content.Context
import br.paulo.tvlauncher.player.OnDemand
import br.paulo.tvlauncher.player.OnDemandTv
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/** A lista do "sob demanda" muda de várias threads (menu, tela que abre, batida): nenhuma troca pode se perder. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class OnDemandListTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()

    private fun esquecerMemoria() = OnDemandTv::class.java.getDeclaredField("cache").run { isAccessible = true; set(null, null) }
    @Before fun antes() = esquecerMemoria()
    @After fun depois() = esquecerMemoria()

    @Test fun trocasAoMesmoTempoNaoSePerdem() {
        val todos = (0 until 400).map { OnDemand.Entry("app.n$it", "App $it") }
        ctx.getSharedPreferences("on_demand", 0).edit().putString("entries", OnDemand.toJson(todos)).commit()
        assertEquals(400, OnDemandTv.entries(ctx).size)
        val largada = CountDownLatch(1)
        (0 until 8).map { t -> thread { largada.await(); for (i in t until 400 step 8) OnDemandTv.forget(ctx, "app.n$i") } }
            .also { largada.countDown() }.forEach { it.join() }
        assertEquals("todas as saídas valem", emptyList<OnDemand.Entry>(), OnDemandTv.entries(ctx))
    }
}
