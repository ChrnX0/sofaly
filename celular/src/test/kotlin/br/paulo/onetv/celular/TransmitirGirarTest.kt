package br.paulo.onetv.celular

import android.content.ComponentName
import android.content.pm.ActivityInfo
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * Caça 10/12/2026: girar o celular recriava o Transmitir e o onDestroy cancelava a pergunta de estado do envio em andamento
 * (rodada++), então a tela voltava em "Enviando…" e nunca saía dali. A tela tem de tratar a rotação sozinha, como o Enviar.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class TransmitirGirarTest {
    @Test fun girarNaoRecriaOTransmitir() {
        val ctx = RuntimeEnvironment.getApplication()
        val info = ctx.packageManager.getActivityInfo(ComponentName(ctx, TransmitirActivity::class.java), 0)
        val cuida = ActivityInfo.CONFIG_ORIENTATION or ActivityInfo.CONFIG_SCREEN_SIZE
        assertTrue("o Transmitir tem de declarar orientation|screenSize", info.configChanges and cuida == cuida)
    }
}
