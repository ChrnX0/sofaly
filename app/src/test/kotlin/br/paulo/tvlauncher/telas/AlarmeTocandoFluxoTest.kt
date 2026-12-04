package br.paulo.tvlauncher.telas

import android.content.Intent
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.AlarmeTocandoActivity
import br.paulo.tvlauncher.AppContext
import br.paulo.tvlauncher.PrevisaoActivity
import br.paulo.tvlauncher.alarm.AlarmeGarantia
import br.paulo.tvlauncher.alarm.Despertador
import br.paulo.tvlauncher.alarm.RingingAlarm
import br.paulo.tvlauncher.home.SplashOverlay
import br.paulo.tvlauncher.resources.R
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
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.util.Calendar
import java.util.concurrent.TimeUnit

/**
 * "Despertador tocando" (checklist 48), sem TV (04/12/2026): a tela de verdade aberta como o Android a abre quando o
 * alarme dispara (id + hora prevista), e o que cada botão faz nos dados dos despertadores.
 * - mostra o nome do despertador (dois no mesmo minuto: "A e B"), Parar e Soneca, com o foco em Parar;
 * - Parar: o de uma vez só se desliga, e com "Bom dia" abre a previsão falada;
 * - Soneca e VOLTAR: o mesmo alarme toca de novo daqui a 10 min;
 * - o mesmo toque entregue duas vezes não toca de novo; um toque que chegou horas depois não acorda a casa;
 * - timer: só Parar, e VOLTAR para.
 * O som (rampa de volume, canal, rádio) e acender a TV pelo HDMI-CEC só se ouvem/veem na TV.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class AlarmeTocandoFluxoTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private var tela: ActivityController<AlarmeTocandoActivity>? = null

    @Before fun preparar() {
        ChaveiroDeTeste.instalar(); AppContext.app = app
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        SplashOverlay.setEnabled(app, false)
    }

    @After fun limpar() {
        runCatching { tela?.pause()?.stop()?.destroy() }
        Despertador.listar(app).forEach { Despertador.apagar(app, it.id) }
        RingingAlarm.release(); RingingAlarm.active = false
    }

    /**
     * Um despertador neste minuto (sem repetir, a não ser [dias]); devolve o alarme e o toque de agora (o começo deste
     * minuto), como o Android entrega. Um toque no futuro não serve: a conferência volta para "agora" marca que está
     * no futuro (relógio adiantado e depois corrigido, AlarmePerdido.marcaNoRelogio).
     */
    private fun criar(nome: String, bomDia: Boolean = false, dias: Int = 0): Pair<Despertador.Alarme, Long> {
        val c = Calendar.getInstance()
        val a = Despertador.salvar(app, Despertador.Alarme(0, c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), dias, nome, true, bomDia = bomDia))
        return a to Despertador.proximaVez(a, System.currentTimeMillis() - 61_000L)!!
    }

    private fun abrir(id: Int, previsto: Long, timer: Boolean = false): AlarmeTocandoActivity {
        val i = Intent(app, AlarmeTocandoActivity::class.java).putExtra(Despertador.EXTRA_ID, id)
            .putExtra(AlarmeGarantia.EXTRA_PREVISTO, previsto).putExtra(AlarmeTocandoActivity.EXTRA_TIMER, timer)
        val c = Robolectric.buildActivity(AlarmeTocandoActivity::class.java, i)
        tela = c
        c.setup()
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS)
        return c.get()
    }

    private fun textos(v: View): List<TextView> = when (v) {
        is TextView -> listOf(v)
        is ViewGroup -> (0 until v.childCount).flatMap { textos(v.getChildAt(it)) }
        else -> emptyList()
    }

    private fun botao(a: AlarmeTocandoActivity, rotulo: Int): TextView? =
        textos(a.window.decorView).firstOrNull { it.text.toString() == app.getString(rotulo) && it.isShown }

    @Test fun mostraONomeEParar() {
        val (a, previsto) = criar("Remédio", bomDia = true)
        val t = abrir(a.id, previsto)
        assertFalse(t.isFinishing)
        assertTrue("o toque segura a fila de quem abre tela", RingingAlarm.active)
        assertTrue("nome do despertador", textos(t.window.decorView).any { it.text.toString() == "Remédio" })
        val parar = botao(t, R.string.al_parar)!!
        assertNotNull(botao(t, R.string.al_soneca))
        assertTrue("o foco começa em Parar", parar.isFocused)

        parar.performClick()
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS)
        assertTrue(t.isFinishing)
        assertFalse("o de uma vez só se desliga", Despertador.listar(app).first { it.id == a.id }.ativo)
        assertNull("sem soneca", Despertador.sonecas(app)[a.id])
        val bomDia = shadowOf(app).nextStartedActivity
        assertEquals("Bom dia abre a previsão", PrevisaoActivity::class.java.name, bomDia?.component?.className)
        assertTrue(bomDia!!.getBooleanExtra(PrevisaoActivity.EXTRA_BOM_DIA, false))
    }

    @Test fun pararSemBomDiaNaoAbreNada() {
        val (a, previsto) = criar("Sem fala")
        val t = abrir(a.id, previsto)
        botao(t, R.string.al_parar)!!.performClick()
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS)
        assertTrue(t.isFinishing)
        assertNull(shadowOf(app).nextStartedActivity)
    }

    @Test fun sonecaEVoltarTocamDeNovoEm10Min() {
        val (a, previsto) = criar("Escola", dias = 0b1111111)
        val t = abrir(a.id, previsto)
        val antes = System.currentTimeMillis()
        botao(t, R.string.al_soneca)!!.performClick()
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS)
        assertTrue(t.isFinishing)
        val em = Despertador.sonecas(app)[a.id]
        assertNotNull("soneca marcada", em)
        assertTrue("daqui a 10 min: ${em!! - antes}", em - antes in 9 * 60_000L..11 * 60_000L)
        assertTrue("o que repete continua ligado", Despertador.listar(app).first { it.id == a.id }.ativo)
        runCatching { tela?.pause()?.stop()?.destroy() }; tela = null

        // VOLTAR com o alarme tocando também é soneca (quem aperta quer dormir mais).
        val (b, pb) = criar("Voltar")
        val t2 = abrir(b.id, pb)
        t2.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS)
        assertTrue(t2.isFinishing)
        assertNotNull("VOLTAR = soneca", Despertador.sonecas(app)[b.id])
    }

    @Test fun doisNoMesmoMinutoTocamNaMesmaTela() {
        val (a, previsto) = criar("Paulo")
        val b = Despertador.salvar(app, Despertador.Alarme(0, a.hora, a.minuto, 0, "Maria", true, bomDia = false))
        val t = abrir(a.id, previsto)
        val esperado = "Paulo" + app.getString(R.string.dur_e) + "Maria"
        assertTrue("os dois nomes: $esperado", textos(t.window.decorView).any { it.text.toString() == esperado })
        botao(t, R.string.al_parar)!!.performClick()
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS)
        assertFalse("Parar vale para os dois", Despertador.listar(app).any { it.id in setOf(a.id, b.id) && it.ativo })
    }

    @Test fun oMesmoToqueDuasVezesNaoTocaDeNovo() {
        val (a, previsto) = criar("Duplo", dias = 0b1111111)
        val t = abrir(a.id, previsto)
        assertFalse(t.isFinishing)
        botao(t, R.string.al_soneca)!!.performClick()
        runCatching { tela?.pause()?.stop()?.destroy() }; tela = null
        val t2 = abrir(a.id, previsto)
        assertTrue("o mesmo toque entregue de novo fecha sem tocar", t2.isFinishing)
    }

    @Test fun toqueQueChegouHorasDepoisNaoAcordaACasa() {
        val (a, _) = criar("Atrasado", dias = 0b1111111)
        val t = abrir(a.id, System.currentTimeMillis() - 3 * 3600_000L)
        assertTrue("chegou 3 h atrasado: não toca", t.isFinishing)
        assertFalse(RingingAlarm.active)
    }

    @Test fun timerSoTemPararEVoltarPara() {
        val t = abrir(0, 0L, timer = true)
        assertFalse(t.isFinishing)
        assertTrue(textos(t.window.decorView).any { it.text.toString() == app.getString(R.string.at_timer) })
        assertNotNull(botao(t, R.string.al_parar))
        assertNull("timer não tem soneca", botao(t, R.string.al_soneca))
        t.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS)
        assertTrue(t.isFinishing)
        assertTrue("timer não cria soneca", Despertador.sonecas(app).isEmpty())
    }
}
