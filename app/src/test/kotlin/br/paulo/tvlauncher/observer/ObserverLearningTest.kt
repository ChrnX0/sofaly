package br.paulo.tvlauncher.observer

import android.app.Application
import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import kotlin.concurrent.thread

/** O que o Observador aprende com cada achado, e a trava única entre ele e os cadernos da Sofy (24/12/2026). */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
class ObserverLearningTest {
    private val app: Context get() = RuntimeEnvironment.getApplication()
    private lateinit var travaDeAntes: Any

    @Before fun ligarTrava() { travaDeAntes = ObserverStore.lock; ObserverStore.lock = ObserverTv }   // como o CoreHooks faz
    @After fun soltarTrava() { ObserverStore.lock = travaDeAntes }

    private fun julgar() = ObserverTv::class.java.getDeclaredMethod("judgeNow", Context::class.java)
        .apply { isAccessible = true }.invoke(ObserverTv, app)

    /** Disco baixo que durou 5 min e passou: era barulho, e o pico tem de aprender isso. */
    @Test fun achadoQueSomeLogoViraLicaoDeBarulho() {
        val agora = System.currentTimeMillis()
        val pendente = JSONObject().put("LOW_DISK", JSONObject().put("at", agora - 5 * 60_000L).put("s", 0.9).put("held", false)
            .put("x", JSONArray(listOf(1.0, 0.0, 0.0, 0.0, 0.0))))
        app.getSharedPreferences(ObserverStore.PREFS, Context.MODE_PRIVATE).edit()
            .putString("active", "LOW_DISK").putString("pico_pending", pendente.toString()).commit()
        ObserverStore.blackBox.put(ObserverCore.Signal.DISK_FREE_MB, 5_000, agora)
        julgar()
        val placar = SofyLearnTv.records(app).filter { it.action == SofyScore.Action.TELL }
        assertEquals(listOf(SofyScore.Outcome.MISS), placar.map { it.outcome })
        assertEquals("o pico deu 0,9 (valia avisar) e errou", false, placar.single().picoAgreed)
    }

    /**
     * O juiz chama [acao] com a trava do Observador na mão. Outra thread que entrou em [acao] antes espera essa mesma trava:
     * se [acao] tiver uma trava própria, cada uma segura o que a outra quer e nenhuma sai.
     */
    private fun naoTrava(acao: () -> Unit) {
        val juiz = thread(isDaemon = true) {
            synchronized(ObserverStore.lock) {
                val outra = thread(isDaemon = true) { acao() }
                while (outra.state != Thread.State.BLOCKED && outra.isAlive) Thread.sleep(5)
                acao()
            }
        }
        juiz.join(10_000)
        assertFalse("as duas threads se esperam para sempre", juiz.isAlive)
    }

    @Test fun placarDaSofyNaoTravaComOJuiz() =
        naoTrava { SofyLearnTv.record(app, SofyScore.Action.SUGGESTION, SofyScore.Outcome.HIT) }

    @Test fun habitosNaoTravamComABatida() {
        SofyHabitsTv.forget(app)   // deixa a lista de pessoas carregada: o save grava de verdade
        naoTrava { SofyHabitsTv.save(app) }
    }
}
