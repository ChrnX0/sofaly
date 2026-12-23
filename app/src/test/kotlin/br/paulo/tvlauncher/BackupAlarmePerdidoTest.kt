package br.paulo.tvlauncher

import android.app.AlarmManager
import android.content.Context
import br.paulo.tvlauncher.backup.BackupNoturno
import br.paulo.tvlauncher.backup.BackupNoturnoRegras as Rg
import br.paulo.tvlauncher.observer.ManutencaoNoturna
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * 22/12: o backup noturno não saiu. O alarme é inexato (janela de 1 h); o app foi instalado 40 min depois da hora, antes
 * de o alarme ser entregue, e o agendar() da reabertura trocou o alarme pendente pelo do dia seguinte.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class BackupAlarmePerdidoTest {
    private val h = 3_600_000L
    private val min = 60_000L

    @Test fun reabrirOAppDentroDaJanelaNaoPulaANoite() {
        val app = RuntimeEnvironment.getApplication()
        val agora = System.currentTimeMillis()
        app.getSharedPreferences("backup_noturno", Context.MODE_PRIVATE).edit()
            .putBoolean("ligado", true).putString("senha_dados", "x")
            .putLong("ligado_desde", agora - 100 * h).putLong("ultimo_ok_em", agora - 24 * h)
            .putLong("ultimo_alarme_em", agora - 24 * h).putLong("armado_para", agora - 40 * min)
            .commit()

        BackupNoturno.agendar(app)
        BackupNoturno.agendar(app)   // um segundo reinício antes de rodar continua contando como perdido

        val alarme = shadowOf(app.getSystemService(AlarmManager::class.java)).scheduledAlarms.single()
        assertTrue("armado para daqui a pouco, não para a noite seguinte", alarme.triggerAtTime - agora in 4 * min..6 * min)
    }

    @Test fun manutencaoENaoPulaANoiteNoReinicio() {
        val app = RuntimeEnvironment.getApplication()
        val agora = System.currentTimeMillis()
        app.getSharedPreferences("manutencao", Context.MODE_PRIVATE).edit().putLong("armado_para", agora - 20 * min).commit()

        ManutencaoNoturna.agendar(app)

        val alarme = shadowOf(app.getSystemService(AlarmManager::class.java)).scheduledAlarms.single()
        assertTrue(alarme.triggerAtTime - agora in 4 * min..6 * min)
    }

    /** Tocou e a montagem falhou: não remarca a cada 5 min, espera o outro domingo. */
    @Test fun retrospectivaQueTocouNaoSeRemarca() {
        val app = RuntimeEnvironment.getApplication()
        val agora = System.currentTimeMillis()
        br.paulo.tvlauncher.settings.Extras.definir(app, br.paulo.tvlauncher.settings.Extras.Chave.RETROSPECTIVA, true)
        app.getSharedPreferences("retrospectiva", Context.MODE_PRIVATE).edit().putLong("armado_para", agora - 20 * min).commit()

        br.paulo.tvlauncher.Retrospectiva.tocou(app)
        br.paulo.tvlauncher.Retrospectiva.agendar(app)

        val alarme = shadowOf(app.getSystemService(AlarmManager::class.java)).scheduledAlarms.single()
        assertTrue(alarme.triggerAtTime - agora > 6 * min)
    }

    @Test fun soEPerdidoOQueArmouENaoRodou() {
        val agora = 1_000 * h
        assertTrue(Rg.alarmePerdido(agora - h, agora - 24 * h, 0, agora))
        assertFalse("ainda no futuro", Rg.alarmePerdido(agora + h, 0, 0, agora))
        assertFalse("já rodou", Rg.alarmePerdido(agora - h, agora - h + min, 0, agora))
        assertFalse("ligado depois daquela hora", Rg.alarmePerdido(agora - h, 0, agora - min, agora))
        assertTrue("TV desligada há dias: faz o que faltou", Rg.alarmePerdido(agora - 72 * h, 0, 0, agora))
        assertFalse("nunca armou", Rg.alarmePerdido(0, 0, 0, agora))
    }
}
