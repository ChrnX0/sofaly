package br.paulo.tvlauncher

import android.content.Context
import android.os.Environment
import android.os.storage.StorageManager
import android.view.View
import android.view.ViewGroup
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.ScreenTestKit.clickable
import br.paulo.tvlauncher.ScreenTestKit.texts
import br.paulo.tvlauncher.ScreenTestKit.waitFor
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.family.UsoTv
import br.paulo.tvlauncher.web.BrowserFavorites
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.StorageVolumeBuilder

/** A lista que se refaz sozinha não tira a pessoa da linha em que ela está (rodada de depuração, 24/12/2026). */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class RebuiltListFocusTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private var shellDeAntes: TvShell.Runner? = null

    @Before fun prepara() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        shellDeAntes = TvShell.runner
    }

    @After fun devolve() { TvShell.runner = shellDeAntes }

    /** Pen drive novo: a TV mede a velocidade por alguns segundos enquanto a pessoa já desce pela lista. */
    @Test fun aMedidaDoPenNaoPuxaOFocoParaCima() {
        val volume = StorageVolumeBuilder("public:8,1", File("/storage/ABCD-1234"), "Pen", android.os.Process.myUserHandle(), Environment.MEDIA_MOUNTED)
            .setIsRemovable(true).setFsUuid("ABCD-1234").build()
        shadowOf(app.getSystemService(StorageManager::class.java)).addStorageVolume(volume)
        val mediu = CountDownLatch(1)
        TvShell.runner = object : TvShell.Runner {
            override fun run(ctx: Context, cmd: String, timeoutMs: Long): String? = when {
                "sm list-disks" in cmd -> "disk:8,0\n---\npublic:8,1 mounted ABCD-1234\n---\nnull\n---\n"
                cmd.startsWith("dd ") -> { mediu.await(10, TimeUnit.SECONDS); "33554432 bytes (32 M) copied, 2.512 s, 13 M/s" }
                else -> null
            }
            override fun ensure(ctx: Context, reason: String, evenIfFine: Boolean) {}
            override fun checkAndHeal(ctx: Context, timeoutMs: Long): List<String>? = null
        }
        val c = Robolectric.buildActivity(StorageActivity::class.java).setup()
        val raiz = { c.get().window.decorView }
        val medindo = app.getString(R.string.st_medindo)
        assertTrue("${texts(raiz())}", waitFor { texts(raiz()).any { medindo in it } })
        val usar = app.getString(R.string.st_usar_tv)
        assertTrue(clickable(raiz(), usar).requestFocus())
        mediu.countDown()
        assertTrue("a medida não chegou", waitFor { texts(raiz()).none { medindo in it } })
        assertTrue("o foco saiu da linha", clickable(raiz(), usar).isFocused)
        c.pause().stop().destroy()
    }

    /** Boas-vindas com "Mais opções" aberto: voltar de um passo continua nele. */
    @Test fun voltarDeUmPassoDasBoasVindasContinuaNele() {
        UsoTv.escolher(app, UsoTv.COMPLETO)
        val c = Robolectric.buildActivity(BoasVindasActivity::class.java).setup()
        val raiz = { c.get().window.decorView }
        clickable(raiz(), app.getString(R.string.pm_mais)).performClick()
        val passo = { clickable(raiz(), app.getString(R.string.bv_claude)) }
        val antes = passo()
        assertTrue(antes.requestFocus())
        c.pause().stop().restart().start().resume()
        ShadowLooper.idleMainLooper()
        assertTrue("a tela não se refez", passo() !== antes)
        assertTrue("o foco voltou para o alto", passo().isFocused)
        c.pause().stop().destroy()
    }

    /** Favoritos do navegador: tirar um deixa o foco no "✕" do que tomou o lugar dele. */
    @Test fun tirarUmFavoritoContinuaNaMesmaAltura() {
        val c = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val a = c.get()
        assertTrue(waitFor { BrowserActivity::class.java.getDeclaredField("web").apply { isAccessible = true }.get(a) != null })
        val guardado = BrowserActivity::class.java.getDeclaredField("guardado").apply { isAccessible = true }.get(a)
        val favoritos = listOf("um", "dois", "tres", "quatro").map { BrowserFavorites.Fav("https://$it.example/", it) }
        guardado.javaClass.methods.first { it.name.startsWith("saveFavorites") }.invoke(guardado, favoritos)
        Class.forName("br.paulo.tvlauncher.BrowserDialogsKt").getMethod("abrirFavoritos", BrowserActivity::class.java).invoke(null, a)
        val caixa = ShadowDialog.getLatestDialog().window!!.decorView
        fun x(site: String): View = (clickable(caixa, site).parent as ViewGroup).let { it.getChildAt(it.childCount - 1) }
        assertTrue(waitFor { x("dois").requestFocus() })
        x("dois").performClick()
        ShadowLooper.idleMainLooper()
        assertEquals(0, texts(caixa).count { it == "dois" })
        assertTrue("o foco saiu da altura do que foi tirado", x("tres").isFocused)
        c.pause().stop().destroy()
    }
}
