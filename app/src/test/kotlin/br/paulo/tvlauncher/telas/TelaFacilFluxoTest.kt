package br.paulo.tvlauncher.telas

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.speech.tts.TextToSpeech
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.MainActivity
import br.paulo.tvlauncher.ModoSimples
import br.paulo.tvlauncher.ModoSimplesActivity
import br.paulo.tvlauncher.home.SplashOverlay
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.settings.Extras
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowTextToSpeech
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * "Tela fácil (cartões grandes e nome falado)" (checklist 263; 04/12/2026), sem TV, de ponta a ponta: com a chave ligada a
 * HOME de verdade abre a Tela fácil no lugar dela; os cartões são os apps escolhidos, grandes (o dobro dos da HOME); o nome do
 * cartão em foco é falado; VOLTAR não sai; sem PIN, "Voltar à tela normal" desliga a chave; desligada de fora, a tela fecha.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class TelaFacilFluxoTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val apps = listOf("com.exemplo.videos" to "Vídeos", "com.exemplo.noticias" to "Notícias", "com.exemplo.musica" to "Música")

    @Before fun preparar() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        SplashOverlay.setEnabled(app, false)
        val pm = shadowOf(app.packageManager)
        apps.forEachIndexed { i, (pacote, nome) ->
            val ai = ApplicationInfo().apply { packageName = pacote; nonLocalizedLabel = nome; uid = 10_200 + i; flags = ApplicationInfo.FLAG_INSTALLED }
            pm.installPackage(PackageInfo().apply { packageName = pacote; applicationInfo = ai })
            val c = ComponentName(pacote, "$pacote.Principal")
            pm.addActivityIfNotPresent(c)
            pm.addIntentFilterForActivity(c, IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER) })
        }
        ShadowTextToSpeech.addLanguageAvailability(Locale.getDefault())
    }

    @After fun limpar() { ShadowTextToSpeech.reset() }

    private fun esperar(ms: Long) {
        repeat((ms / 100).toInt()) { Thread.sleep(100); ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS) }
    }

    /** Os cartões: focáveis com um TextView de nome por cima (o ícone não tem texto). */
    private fun cartoes(v: View): List<View> {
        val aqui = if (v is android.widget.FrameLayout && v.isFocusable && v.isClickable && (0 until v.childCount).any { v.getChildAt(it) is TextView })
            listOf(v) else emptyList()
        return aqui + ((v as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { cartoes(g.getChildAt(it)) } } ?: emptyList())
    }
    private fun nome(cartao: View) = (0 until (cartao as ViewGroup).childCount).map { cartao.getChildAt(it) }.filterIsInstance<TextView>().first().text.toString()

    private fun textos(v: View): List<TextView> = when (v) {
        is TextView -> listOf(v)
        is ViewGroup -> (0 until v.childCount).flatMap { textos(v.getChildAt(it)) }
        else -> emptyList()
    }

    @Test fun desligadaAHomeFicaNormal() {
        Extras.definir(app, Extras.Chave.MODO_SIMPLES, false)
        val home = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS)
        val aberta = generateSequence { shadowOf(home).nextStartedActivity }.take(20).toList()
        assertTrue("sem a chave, a HOME não abre a Tela fácil: $aberta",
            aberta.none { it.component?.className == ModoSimplesActivity::class.java.name })
        home.finish()
    }

    @Test fun ligadaAHomeAbreATelaFacilComCartoesGrandesENomeFalado() {
        Extras.definir(app, Extras.Chave.MODO_SIMPLES, true)
        ModoSimples.definirEscolhidos(app, apps.map { it.first })

        // A HOME de verdade passa a vez para a Tela fácil.
        val home = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS)
        val pedido = generateSequence { shadowOf(home).nextStartedActivity }.take(20)
            .firstOrNull { it.component?.className == ModoSimplesActivity::class.java.name }
        assertTrue("com a chave ligada, a HOME abre a Tela fácil", pedido != null)

        val ctl = Robolectric.buildActivity(ModoSimplesActivity::class.java, pedido).setup()
        val a = ctl.get()
        // A voz fica pronta (o motor responde que iniciou).
        val tts = ShadowTextToSpeech.getLastTextToSpeechInstance()
        shadowOf(tts).onInitListener.onInit(TextToSpeech.SUCCESS)
        esperar(2500)

        val cs = cartoes(a.window.decorView)
        assertEquals("os apps escolhidos, na ordem: ${cs.map(::nome)}", apps.map { it.second }, cs.map(::nome).take(3))
        val dens = a.resources.displayMetrics.density
        for (c in cs) assertTrue("cartão grande (${c.width / dens} dp)", c.width / dens >= 240f && c.height / dens >= 140f)
        val nomeSp = textos(cs.first()).first().textSize / a.resources.displayMetrics.scaledDensity
        assertTrue("nome em letra grande ($nomeSp sp)", nomeSp >= 26f)

        // O foco no 2º cartão fala o nome dele.
        cs[1].requestFocus()
        ShadowLooper.idleMainLooper(300, TimeUnit.MILLISECONDS)
        assertEquals(apps[1].second, shadowOf(tts).lastSpokenText)
        cs[2].requestFocus()
        ShadowLooper.idleMainLooper(300, TimeUnit.MILLISECONDS)
        assertEquals(apps[2].second, shadowOf(tts).lastSpokenText)

        // VOLTAR não sai: esta é a HOME.
        @Suppress("DEPRECATION") a.onBackPressed()
        assertFalse("VOLTAR não fecha a Tela fácil", a.isFinishing)

        // OK abre o app do cartão.
        cs[0].performClick()
        val abriu = shadowOf(a).nextStartedActivity
        assertEquals(apps[0].first, abriu?.component?.packageName ?: abriu?.`package`)

        // Sem PIN: "Voltar à tela normal" desliga a chave e fecha.
        val sair = textos(a.window.decorView).first { it.text.toString() == app.getString(R.string.ms_voltar) }
        assertTrue("sair é focável", sair.isFocusable)
        sair.performClick()
        assertFalse(ModoSimples.ligado(app))
        assertTrue(a.isFinishing)
        home.finish()
    }

    /**
     * Defeito da Revisão (checklist 62, 04/12/2026): o leitor de tela recebia os cartões com texto vazio. O nó focável de
     * cada cartão diz o nome do app (inteiro, mesmo quando o texto na tela termina em "…"), e o nome e o ícone não viram
     * nós soltos que o leitor leria de novo.
     */
    @Test fun cartoesChegamAoLeitorDeTelaComONome() {
        Extras.definir(app, Extras.Chave.MODO_SIMPLES, true)
        ModoSimples.definirEscolhidos(app, apps.map { it.first })
        val a = Robolectric.buildActivity(ModoSimplesActivity::class.java).setup().get()
        esperar(1500)
        val cs = cartoes(a.window.decorView)
        assertTrue("há cartões", cs.size >= apps.size)
        for (c in cs) {
            val no = c.createAccessibilityNodeInfo()
            val dito = (no.contentDescription ?: no.text)?.toString().orEmpty()
            assertEquals("o leitor diz o nome do cartão", nome(c), dito)
            assertTrue("o cartão é focável para o leitor", no.isFocusable && no.isClickable)
            for (i in 0 until (c as ViewGroup).childCount)
                assertFalse("filho ${c.getChildAt(i).javaClass.simpleName} não é lido de novo", c.getChildAt(i).isImportantForAccessibility)
        }
        val sair = textos(a.window.decorView).first { it.text.toString() == app.getString(R.string.ms_voltar) }
        assertEquals(app.getString(R.string.ms_voltar), sair.createAccessibilityNodeInfo().text?.toString())
        a.finish()
    }

    @Test fun desligadaDeForaComATelaAbertaFecha() {
        Extras.definir(app, Extras.Chave.MODO_SIMPLES, true)
        ModoSimples.definirEscolhidos(app, apps.map { it.first })
        val a = Robolectric.buildActivity(ModoSimplesActivity::class.java).setup().get()
        esperar(1500)
        assertFalse(a.isFinishing)
        Extras.definir(app, Extras.Chave.MODO_SIMPLES, false)   // painel, receita desfeita, celular...
        ShadowLooper.idleMainLooper(300, TimeUnit.MILLISECONDS)
        assertTrue("desligada de fora, a Tela fácil fecha na hora", a.isFinishing)
    }
}
