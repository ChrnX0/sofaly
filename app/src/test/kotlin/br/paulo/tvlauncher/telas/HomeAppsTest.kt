package br.paulo.tvlauncher.telas

import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.ResolveInfo
import br.paulo.tvlauncher.Config
import br.paulo.tvlauncher.home.HomeApps
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config as RoboConfig
import org.robolectric.annotation.ConscryptMode

/** A regra única de "quais apps a HOME mostra" (HomeApps, G 02/12/2026), a mesma da HOME, da IA e da escolha de apps. */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@RoboConfig(sdk = [34])
class HomeAppsTest {
    private val ctx get() = org.robolectric.RuntimeEnvironment.getApplication()

    private fun ri(pacote: String, sistema: Boolean) = ResolveInfo().apply {
        activityInfo = ActivityInfo().apply {
            packageName = pacote
            applicationInfo = ApplicationInfo().apply { packageName = pacote; flags = if (sistema) ApplicationInfo.FLAG_SYSTEM else 0 }
        }
    }

    @Test fun instaladoPorVoceEntra() {
        assertEquals(true, HomeApps.shows(ri("com.exemplo.video", sistema = false)))
        assertEquals(true, HomeApps.installedByUser(ri("com.exemplo.video", sistema = false)))
    }

    @Test fun deSistemaSoOsDeSempreMostrar() {
        assertEquals(false, HomeApps.shows(ri("com.exemplo.fabrica", sistema = true)))
        for (p in Config.SEMPRE_MOSTRAR) assertEquals(p, true, HomeApps.shows(ri(p, sistema = true)))
    }

    @Test fun nosEAsConfiguracoesNuncaEntram() {
        assertEquals(true, HomeApps.isOurs(ctx, ctx.packageName))
        assertEquals(true, HomeApps.isOurs(ctx, Config.PACOTE_CONFIG))
        assertEquals(false, HomeApps.isOurs(ctx, "com.exemplo.video"))
    }
}
