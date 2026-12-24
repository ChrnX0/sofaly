package br.paulo.tvlauncher.telas

import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.ResolveInfo
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.MainActivity
import br.paulo.tvlauncher.home.SplashOverlay
import br.paulo.tvlauncher.home.abrir
import br.paulo.tvlauncher.home.prefsApps
import br.paulo.tvlauncher.motivoDosArquivos
import br.paulo.tvlauncher.StorageActivity
import br.paulo.tvlauncher.resources.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode

/** O que a HOME faz quando o Android recusa um app ou uma ação do menu dele (24/12/2026): avisa, sem cair e sem texto cru. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class AppQueNaoAbreTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @Suppress("DEPRECATION")
    @Test fun appRecusadoPeloAndroidNaoDerrubaAHome() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        SplashOverlay.setEnabled(app, false)
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        // O sistema lista a tela de abrir, mas ela não existe mais na hora de abrir (atualização em curso).
        val pedido = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER).setPackage("com.exemplo.sumiu")
        shadowOf(app.packageManager).addResolveInfoForIntent(pedido, ResolveInfo().apply {
            activityInfo = ActivityInfo().apply { packageName = "com.exemplo.sumiu"; name = "com.exemplo.sumiu.Tela"
                applicationInfo = ApplicationInfo().apply { packageName = "com.exemplo.sumiu" } }
        })
        assertNotNull(a.packageManager.getLeanbackLaunchIntentForPackage("com.exemplo.sumiu"))
        shadowOf(app).checkActivities(true)
        try { a.abrir("com.exemplo.sumiu") } finally { shadowOf(app).checkActivities(false) }
        assertFalse(a.isFinishing)
        assertNull("não abriu: não conta como aberto", a.prefsApps().getString("f:com.exemplo.sumiu", null))
    }

    @Test fun motivoDaMudancaDeArmazenamentoNuncaECru() {
        assertEquals(app.getString(R.string.st_f_sem_espaco), StorageActivity.textoDoMotivo(app, "Failure [MOVE_FAILED_INSUFFICIENT_STORAGE]"))
        assertFalse("MOVE_FAILED" in StorageActivity.textoDoMotivo(app, "Failure [MOVE_FAILED_XYZ]"))
    }

    @Test fun motivoDosArquivosTraduzido() {
        assertEquals(app.getString(R.string.home_instalar_lugar_sem_shell), motivoDosArquivos(app, "sem acesso avançado"))
        assertFalse("Exception" in motivoDosArquivos(app, "java.lang.SecurityException: uid 2000"))
    }
}
