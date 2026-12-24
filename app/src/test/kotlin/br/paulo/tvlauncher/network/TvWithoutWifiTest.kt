package br.paulo.tvlauncher.network

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowContextImpl

/** Aparelho sem Wi-Fi no hardware (caixa só com cabo): o Android devolve null no lugar do serviço, e o diagnóstico tem de sair. */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], application = android.app.Application::class)
class TvWithoutWifiTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @Before fun semWifi() {
        Shadow.extract<ShadowContextImpl>(app.baseContext).removeSystemService(Context.WIFI_SERVICE)
        assertNull(app.getSystemService(Context.WIFI_SERVICE))
    }

    @Test fun oDiagnosticoDaInternetSai() = assertEquals(0, DiagnosticoInternet.medir(app).dbm)

    @Test fun oRoteadorNaoAchaUmIpDeWifi() {
        assertNull(UnifiCliente.ipDaTv(app))
        assertFalse(UnifiCliente.wifiDaTv(app).conectadaNoWifi)
    }
}
