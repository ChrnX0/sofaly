package br.paulo.tvlauncher.telas

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import br.paulo.tvlauncher.AppContext
import br.paulo.tvlauncher.MainActivity
import br.paulo.tvlauncher.RotinaAcordarActivity
import br.paulo.tvlauncher.Rotinas
import br.paulo.tvlauncher.alarm.RingingAlarm
import br.paulo.tvlauncher.privilege.JanelaNaFrente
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
import org.robolectric.shadows.ShadowLooper
import java.util.Calendar
import java.util.concurrent.TimeUnit

/**
 * "Rotina de acordar" (checklist 52), sem TV (04/12/2026): do disparo da rotina até o app aberto.
 * - "Ligar e abrir um app": a rotina abre a tela de acordar com o app; ela acende a tela e, 1,5 s depois, abre o app
 *   e some. A de uma vez só se desliga depois de rodar;
 * - "Ligar" com a TV apagada: a tela de acordar abre a HOME; com a tela acesa e alguém vendo outro app: não faz nada;
 * - app que não existe mais: abre a HOME no lugar;
 * - com o despertador tocando: a rotina espera na fila e só abre depois que o alarme é parado.
 * Acender a TV pelo HDMI-CEC só se vê na TV.
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class RotinaAcordarFluxoTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val globo = "com.globo.play"

    @Before fun preparar() {
        ChaveiroDeTeste.instalar(); AppContext.app = app
        // Um app de TV instalado, com a entrada da tela inicial da TV (LEANBACK_LAUNCHER).
        val pm = shadowOf(app.packageManager)
        val cn = ComponentName(globo, "$globo.TvActivity")
        pm.addActivityIfNotPresent(cn)
        pm.addIntentFilterForActivity(cn, IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER) })
        JanelaNaFrente.apareceu(app.packageName, MainActivity::class.java.name)   // a HOME na frente
    }

    @After fun limpar() { RingingAlarm.release(); RingingAlarm.active = false
        JanelaNaFrente.apareceu(app.packageName, MainActivity::class.java.name) }

    private fun telaAcesa(v: Boolean) = shadowOf(app.getSystemService(PowerManager::class.java)).setIsInteractive(v)

    /** Uma rotina para este minuto (uma vez só), já gravada. */
    private fun rotina(acao: Rotinas.Acao, pacote: String = ""): Rotinas.Rotina {
        val c = Calendar.getInstance()
        return Rotinas.salvar(app, Rotinas.Rotina(0, c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), 0, acao, pacote))
    }

    private fun proximaTela(): Intent? = shadowOf(app).nextStartedActivity

    /** Abre a tela de acordar com o pedido da rotina e espera o 1,5 s dela. Devolve o que ela abriu. */
    private fun acordarCom(pedido: Intent): Pair<RotinaAcordarActivity, Intent?> {
        val a = Robolectric.buildActivity(RotinaAcordarActivity::class.java, pedido).setup().get()
        assertNull("nada antes do 1,5 s", shadowOf(a).nextStartedActivity ?: proximaTela())
        ShadowLooper.idleMainLooper(1600, TimeUnit.MILLISECONDS)
        return a to (shadowOf(a).nextStartedActivity ?: proximaTela())
    }

    @Test fun ligarEAbrirOApp() {
        telaAcesa(false)
        val r = rotina(Rotinas.Acao.ABRIR, globo)
        Rotinas.rodar(app, r.id)
        val pedido = proximaTela()
        assertNotNull("a rotina abre a tela de acordar", pedido)
        assertEquals(RotinaAcordarActivity::class.java.name, pedido!!.component?.className)
        assertEquals(globo, pedido.getStringExtra("pacote"))
        assertFalse("a de uma vez só se desliga", Rotinas.listar(app).first { it.id == r.id }.ativa)

        val (a, abriu) = acordarCom(pedido)
        assertEquals("abre o app da rotina", globo, abriu?.component?.packageName ?: abriu?.`package`)
        assertTrue("e some", a.isFinishing)
    }

    @Test fun ligarComATvApagadaAbreAHome() {
        telaAcesa(false)
        Rotinas.rodar(app, rotina(Rotinas.Acao.LIGAR).id)
        val pedido = proximaTela()
        assertEquals(RotinaAcordarActivity::class.java.name, pedido?.component?.className)
        assertNull(pedido!!.getStringExtra("pacote"))
        val (_, abriu) = acordarCom(pedido)
        assertEquals("sem app: a HOME", MainActivity::class.java.name, abriu?.component?.className)
    }

    @Test fun ligarComAlguemVendoNaoInterrompe() {
        telaAcesa(true)
        JanelaNaFrente.apareceu("com.netflix.ninja", "com.netflix.ninja.MainActivity")
        Rotinas.rodar(app, rotina(Rotinas.Acao.LIGAR).id)
        assertNull("tela acesa com outro app na frente: não abre nada", proximaTela())
    }

    @Test fun appQueSumiuAbreAHome() {
        val pedido = Intent(app, RotinaAcordarActivity::class.java).putExtra("pacote", "com.nao.existe")
        val (_, abriu) = acordarCom(pedido)
        assertEquals(MainActivity::class.java.name, abriu?.component?.className)
    }

    @Test fun comODespertadorTocandoEsperaNaFila() {
        telaAcesa(false)
        RingingAlarm.active = true
        Rotinas.rodar(app, rotina(Rotinas.Acao.ABRIR, globo).id)
        assertNull("não passa por cima do alarme", proximaTela())
        val fila = RingingAlarm.release()
        assertEquals("abre depois que o alarme para", 1, fila.size)
        assertEquals(RotinaAcordarActivity::class.java.name, fila.single().component?.className)
        assertEquals(globo, fila.single().getStringExtra("pacote"))
    }
}
