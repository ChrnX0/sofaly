package br.paulo.tvlauncher.telas

import android.content.Intent
import br.paulo.tvlauncher.settings.Grupo
import android.content.pm.ResolveInfo
import android.content.pm.ServiceInfo
import android.media.tv.TvContract
import android.media.tv.TvInputInfo
import android.media.tv.TvInputManager
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.AppContext
import br.paulo.tvlauncher.ConfigLauncherActivity
import br.paulo.tvlauncher.EntradasTv
import br.paulo.tvlauncher.home.HomeAppLoader
import br.paulo.tvlauncher.home.SplashOverlay
import br.paulo.tvlauncher.settings.Extras
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/** As entradas que a "TV" deste teste tem (o Robolectric não tem um TvInputManager com entradas). */
@Implements(TvInputManager::class)
class EntradasDeTeste {
    companion object { @JvmStatic var lista: List<TvInputInfo> = emptyList() }
    @Implementation fun getTvInputList(): List<TvInputInfo> = lista
}

/**
 * "Entradas HDMI em Aplicativos (só em TV com entrada)", sem TV (checklist 260; 04/12/2026). A Sala é um Chromecast,
 * sem entrada: lá o recurso nunca aparece, e só um teste mostra o caminho de uma TV com HDMI.
 * - sem entrada (Chromecast): a chave nem aparece em Configurações › Tela inicial › Mais opções e a linha de apps fica igual;
 * - com HDMI 1, HDMI 2 e um sintonizador: as duas HDMI viram cards da linha de apps (o sintonizador não), a chave aparece,
 *   e desligá-la tira os cards;
 * - abrir um card pede ao Android o canal de passagem daquela entrada (o mesmo do launcher do fabricante).
 * As entradas são de mentira ([EntradasDeTeste]); trocar de entrada de verdade só numa TV com HDMI.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi", shadows = [EntradasDeTeste::class])
class EntradasHdmiTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @Before fun preparar() {
        ChaveiroDeTeste.instalar(); AppContext.app = app
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        SplashOverlay.setEnabled(app, false)
        EntradasDeTeste.lista = emptyList()
        // O serviço de entradas do Android (o Robolectric não registra um): as chamadas ao serviço não fazem nada, e a
        // lista vem de EntradasDeTeste.
        @Suppress("UNCHECKED_CAST")
        val tipo = Class.forName("android.media.tv.ITvInputManager") as Class<android.os.IInterface>
        val servico = java.lang.reflect.Proxy.newProxyInstance(tipo.classLoader, arrayOf(tipo)) { _, m, _ ->
            when (m.returnType) {
                java.lang.Boolean.TYPE -> false
                Integer.TYPE -> 0
                java.lang.Long.TYPE -> 0L
                android.os.IBinder::class.java -> android.os.Binder()
                java.util.List::class.java -> emptyList<Any>()
                else -> null
            }
        } as android.os.IInterface
        org.robolectric.shadows.ShadowServiceManager.addBinderService(android.content.Context.TV_INPUT_SERVICE, tipo, servico)
    }

    @After fun limpar() { EntradasDeTeste.lista = emptyList() }

    /** Uma entrada como o Android a descreve (construtor interno do TvInputInfo, o mesmo que o sistema usa). */
    private fun entrada(id: String, nome: String, tipo: Int): TvInputInfo {
        val ri = ResolveInfo().apply { serviceInfo = ServiceInfo().apply { packageName = "com.fabricante.tvinput"; name = "Entradas" } }
        val c = TvInputInfo::class.java.declaredConstructors.first { it.parameterCount == 18 }.apply { isAccessible = true }
        return c.newInstance(ri, id, tipo, true, nome, 0, null, null, null, null, false, false, 0, null, false, 0, null, null) as TvInputInfo
    }

    private fun comHdmi() {
        EntradasDeTeste.lista = listOf(
            entrada("com.fabricante.tvinput/.Entradas/HW2", "HDMI 2", TvInputInfo.TYPE_HDMI),
            entrada("com.fabricante.tvinput/.Sintonizador", "Antena", TvInputInfo.TYPE_TUNER),
            entrada("com.fabricante.tvinput/.Entradas/HW1", "HDMI 1", TvInputInfo.TYPE_HDMI),
        )
    }

    private fun textos(v: View): List<String> = when (v) {
        is TextView -> listOf(v.text.toString())
        is ViewGroup -> (0 until v.childCount).flatMap { textos(v.getChildAt(it)) }
        else -> emptyList()
    }

    private fun linha(v: View, titulo: String): View? {
        if (v.javaClass.simpleName == "LinhaCfg" && textos(v).firstOrNull() == titulo) return v
        return (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { linha(g.getChildAt(it), titulo) } }
    }

    private val tituloChave get() = Extras.titleAndDetail(Extras.label(app, Extras.Chave.ENTRADAS_TV)).first

    private fun abaTelaInicial(): ConfigLauncherActivity {
        val c = Robolectric.buildActivity(ConfigLauncherActivity::class.java,
            Intent(app, ConfigLauncherActivity::class.java).putExtra(ConfigLauncherActivity.EXTRA_ABA, 0)).setup().get()
        ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS)
        if (c.modoGrupos) c.abrirGrupo(Grupo.ASSISTIR)   // a chave das entradas mora em Assistir (ConfigGroups)
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS)
        return c
    }

    private fun cardsDeEntrada() = HomeAppLoader.load(app).apps.filter { EntradasTv.eh(it.pacote) }

    @Test fun semEntradaNadaMuda() {
        assertNotNull("o Robolectric tem o serviço de entradas", app.getSystemService(TvInputManager::class.java))
        assertFalse(EntradasTv.existe(app))
        assertTrue(cardsDeEntrada().isEmpty())
        val c = abaTelaInicial()
        assertNull("num aparelho sem entrada a chave não aparece", linha(c.window.decorView, tituloChave))
        c.finish()
    }

    @Test fun hdmiViramCardsEAChaveTira() {
        comHdmi()
        assertTrue(EntradasTv.existe(app))
        val cards = cardsDeEntrada()
        assertEquals("as duas HDMI, em ordem; o sintonizador fica de fora", listOf("HDMI 1", "HDMI 2"), cards.map { it.nome })
        assertEquals("entrada:com.fabricante.tvinput/.Entradas/HW1", cards[0].pacote)

        val c = abaTelaInicial()
        val l = linha(c.window.decorView, tituloChave)
        assertNotNull("com entrada, a chave aparece em Tela inicial › Mais opções", l)
        assertTrue("vem ligada de fábrica", Extras.ligado(app, Extras.Chave.ENTRADAS_TV))
        l!!.performClick()
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS)
        assertFalse(Extras.ligado(app, Extras.Chave.ENTRADAS_TV))
        assertTrue("desligada, os cards somem", cardsDeEntrada().isEmpty())
        c.finish()
    }

    @Test fun abrirOCardPedeOCanalDaquelaEntrada() {
        comHdmi()
        val card = cardsDeEntrada().first { it.nome == "HDMI 2" }
        assertTrue(EntradasTv.abrir(app, card.pacote))
        val pedido = shadowOf(app).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, pedido.action)
        assertEquals(TvContract.buildChannelUriForPassthroughInput("com.fabricante.tvinput/.Entradas/HW2"), pedido.data)
    }
}
