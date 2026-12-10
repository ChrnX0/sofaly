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
 * Caça 10/12/2026: com a pergunta "Em qual casa fica esta TV?" aberta, girar recriava a lista, o onDestroy dispensava o
 * diálogo e o QR lido se perdia sem aviso (era preciso ler de novo). A lista trata a rotação sozinha, como o controle.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class TvsGirarTest {
    @Test fun girarNaoRecriaALista() {
        val ctx = RuntimeEnvironment.getApplication()
        val info = ctx.packageManager.getActivityInfo(ComponentName(ctx, TvsActivity::class.java), 0)
        val cuida = ActivityInfo.CONFIG_ORIENTATION or ActivityInfo.CONFIG_SCREEN_SIZE
        assertTrue("a lista de TVs tem de declarar orientation|screenSize", info.configChanges and cuida == cuida)
    }
}
