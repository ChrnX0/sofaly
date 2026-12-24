package br.paulo.tvlauncher

import android.app.Dialog
import android.os.Process
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.backup.BackupAutomatico
import br.paulo.tvlauncher.backup.BackupCompleto
import br.paulo.tvlauncher.resources.R
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowProcess
import java.util.concurrent.TimeUnit

/**
 * Restaurar um backup e sair da tela antes de terminar (24/12/2026): os dados novos já estão no disco, então o processo tem de
 * reiniciar do mesmo jeito. Antes, com a tela fechada, ele seguia com as preferências antigas na memória e gravava por cima.
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi", application = android.app.Application::class)
class RestoreClosedScreenTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val senha = "senha-de-teste-123"
    private lateinit var tela: ActivityController<BackupNoturnoActivity>

    @Before fun preparar() {
        AppContext.app = app
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        ShadowProcess.clearKilledProcesses()
        tela = Robolectric.buildActivity(BackupNoturnoActivity::class.java).setup()
        esperar(500)
    }

    @After fun limpar() = ShadowProcess.clearKilledProcesses()

    private fun reiniciou() = ShadowProcess.wasKilled(Process.myPid())

    private fun esperar(ms: Long) =
        repeat((ms / 50).toInt()) { Thread.sleep(50); ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS) }

    private fun ateReiniciar(): Boolean {
        repeat(200) { if (reiniciou()) return true; esperar(100) }
        return reiniciou()
    }

    private fun todas(v: View): List<View> =
        listOf(v) + ((v as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { todas(g.getChildAt(it)) } } ?: emptyList())

    private fun ultima(): Dialog = ShadowDialog.getLatestDialog()

    private fun clicar(texto: String) {
        val t = todas(ultima().window!!.decorView).firstOrNull { it is TextView && texto in it.text.toString() } ?: error("sem \"$texto\" na tela")
        generateSequence(t) { it.parent as? View }.first { it.hasOnClickListeners() }.performClick()
    }

    /** Pede a senha do backup [ler] e aperta OK. */
    private fun restaurar(comSenha: String, ler: () -> String) {
        BackupNoturnoActivity::class.java.declaredMethods.first {
            it.name.startsWith("pedirSenhaRestaurar") && it.parameterTypes.firstOrNull() == String::class.java && it.parameterCount == 2 }
            .apply { isAccessible = true }.invoke(tela.get(), "teste", ler)
        esperar(200)
        todas(ultima().window!!.decorView).filterIsInstance<EditText>().single().setText(comSenha)
        clicar(app.getString(android.R.string.ok))
    }

    @Test fun backupCompletoComATelaFechadaReinicia() {
        val texto = BackupCompleto.exportar(app, senha)
        restaurar(senha) { texto }
        tela.pause().stop().destroy()   // Voltar antes de o fundo terminar: a resposta só chega depois disto
        assertTrue("ficou rodando com os dados antigos", ateReiniciar())
    }

    @Test fun senhaErradaNaoReinicia() {
        val texto = BackupCompleto.exportar(app, senha)
        restaurar("outra-senha-123") { texto }
        tela.pause().stop().destroy()
        esperar(8000)
        assertFalse(reiniciou())
    }

    @Test fun copiaAutomaticaComATelaFechadaReinicia() {
        app.getSharedPreferences("launcher", 0).edit().putString("teste", "x").commit()
        val copia = BackupAutomatico.gravarSePreciso(app, System.currentTimeMillis()) ?: error("sem cópia")
        Class.forName("br.paulo.tvlauncher.BackupOnTvKt").getDeclaredMethod("copiasAutomaticas", BackupNoturnoActivity::class.java)
            .apply { isAccessible = true }.invoke(null, tela.get())
        esperar(1500)
        clicar(br.paulo.tvlauncher.backup.BackupNoturnoRegras.diaDoNome(copia.name)); esperar(300)
        clicar(app.getString(R.string.tvp_restaurar))
        tela.pause().stop().destroy()
        assertTrue("ficou rodando com os dados antigos", ateReiniciar())
    }
}
