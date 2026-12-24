package br.paulo.tvlauncher.games

import android.content.Context
import android.content.ContextWrapper
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/** TV só com porta de rede: o Android devolve nulo no lugar do serviço de Wi-Fi, e medir a rede para jogar quebrava (24/12/2026). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class NoWifiHardwareTest {
    private val semWifi = object : ContextWrapper(RuntimeEnvironment.getApplication()) {
        override fun getSystemService(name: String): Any? = if (name == Context.WIFI_SERVICE) null else super.getSystemService(name)
    }

    @Test fun semServicoDeWifiOSinalEhDesconhecido() = assertEquals(-127, JogosTv.sinalWifi(semWifi))
}
