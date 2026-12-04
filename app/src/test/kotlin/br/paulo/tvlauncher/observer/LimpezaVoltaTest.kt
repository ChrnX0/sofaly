package br.paulo.tvlauncher.observer

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import br.paulo.tvlauncher.TvShell
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * "Medir antes e depois" (checklist 236, Sala 04/12/2026): a volta às Configurações rodou, mas o PS Remote Play abriu
 * outra tela por cima DEPOIS e a TV ficou no app. Agora os apps medidos param de novo, a volta confere quem ficou na
 * frente (topResumedActivity) e se repete. O shell é de mentira: grava os comandos e responde como a TV respondeu.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class LimpezaVoltaTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val remoto = "com.exemplo.remoteplay"
    private val comandos = ArrayList<String>()
    private val topos = ArrayDeque<String>()
    private var antesRunner: TvShell.Runner? = null
    private var antesEsperar: ((Long) -> Unit)? = null

    @Before fun preparar() {
        val pm = shadowOf(app.packageManager)
        val ai = ApplicationInfo().apply { packageName = remoto; nonLocalizedLabel = "Remote"; flags = ApplicationInfo.FLAG_INSTALLED }
        pm.installPackage(PackageInfo().apply { packageName = remoto; applicationInfo = ai })
        val c = ComponentName(remoto, "$remoto.Splash")
        pm.addActivityIfNotPresent(c)
        pm.addIntentFilterForActivity(c, IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER) })
        antesRunner = TvShell.runner
        TvShell.runner = object : TvShell.Runner {
            override fun run(ctx: Context, cmd: String, timeoutMs: Long): String? {
                comandos += cmd
                return when {
                    cmd.contains("am start -W") -> "Starting: Intent { cmp=$remoto/.Splash }\nStatus: ok\nTotalTime: 1800\nComplete\n"
                    cmd.startsWith("dumpsys activity") -> "  topResumedActivity=ActivityRecord{3c1b2e5 u0 ${topos.removeFirstOrNull() ?: app.packageName}/.Tela t12}"
                    else -> ""
                }
            }
            override fun ensure(ctx: Context, reason: String, evenIfFine: Boolean) {}
            override fun checkAndHeal(ctx: Context, timeoutMs: Long): List<String>? = emptyList()
        }
        antesEsperar = LimpezaMedida.esperar
        LimpezaMedida.esperar = {}
    }

    @After fun limpar() {
        TvShell.runner = antesRunner
        antesEsperar?.let { LimpezaMedida.esperar = it }
    }

    private fun voltas() = comandos.count { it.startsWith("am start -f 0x20000") }

    @Test fun appQueAbreOutraTelaDepoisDaVoltaEParadoEAVoltaSeRepete() {
        topos += remoto   // 1ª conferência: a 2ª tela do app chegou por cima das Configurações
        val m = LimpezaMedida.medirAgora(app, listOf(remoto))
        assertEquals(mapOf(remoto to 1800L), m.abrirMs)
        val medir = comandos.indexOfFirst { it.contains("am start -W") }
        val parar = comandos.indexOfFirst { it == "am force-stop $remoto" }
        assertTrue("o app medido para de novo depois da medida: $comandos", parar > medir)
        assertTrue("e antes da volta", parar < comandos.indexOfFirst { it.startsWith("am start -f 0x20000") })
        assertEquals("o app ainda estava na frente: volta de novo ($comandos)", 2, voltas())
        assertTrue(comandos.last().startsWith("dumpsys activity"))
    }

    @Test fun voltaQueDaCertoNaoSeRepete() {
        LimpezaMedida.medirAgora(app, listOf(remoto))
        assertEquals(1, voltas())
    }

    @Test fun appTeimosoParaDepoisDeTresVoltas() {
        repeat(5) { topos += remoto }
        LimpezaMedida.medirAgora(app, listOf(remoto))
        assertEquals("no máximo 3 voltas", 3, voltas())
    }

    @Test fun nenhumAppAbertoNaoMexeNaTela() {
        LimpezaMedida.medirAgora(app, listOf("com.nao.instalado"))
        assertTrue(comandos.isEmpty())
    }

    @Test fun pacoteDoTopo() {
        assertEquals("com.sony.playstation.remoteplay",
            LimpezaMedida.pacoteDoTopo("  topResumedActivity=ActivityRecord{a1 u0 com.sony.playstation.remoteplay/.Main t9}"))
        assertEquals("tv.sofaly.launcher", LimpezaMedida.pacoteDoTopo("mResumedActivity: ActivityRecord{b2 u10 tv.sofaly.launcher/br.paulo.tvlauncher.ConfigLauncherActivity t3}"))
        assertNull(LimpezaMedida.pacoteDoTopo(""))
        assertNull(LimpezaMedida.pacoteDoTopo(null))
    }

    @Test fun semComoConferirConfiaNaVolta() {
        var voltou = 0
        assertTrue(LimpezaMedida.voltarEConferir("nos", { voltou++ }, { null }, {}))
        assertEquals(1, voltou)
        assertFalse(LimpezaMedida.voltarEConferir("nos", { voltou++ }, { "outro" }, {}, tentativas = 2))
        assertEquals(3, voltou)
    }
}
