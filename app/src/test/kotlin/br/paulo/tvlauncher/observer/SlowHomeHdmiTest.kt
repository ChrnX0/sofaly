package br.paulo.tvlauncher.observer

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import br.paulo.tvlauncher.CodeSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.AudioDeviceInfoBuilder

/** #714: o SLOW_HOME anota se havia tela na ponta do HDMI, e a rodada sem tela não vira alarme. */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
class SlowHomeHdmiTest {
    private val app: Context get() = RuntimeEnvironment.getApplication()

    private fun saidas(vararg tipos: Int) = shadowOf(app.getSystemService(AudioManager::class.java))
        .setOutputDevices(tipos.map { AudioDeviceInfoBuilder.newBuilder().setType(it).build() })

    private fun leitura(on: Boolean?, why: String) = HdmiLink.Reading(on, why)

    @Test fun ligadaDepoisDesligada() {
        saidas(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_HDMI)
        assertEquals(leitura(true, "hdmi_output"), HdmiLink.read(app))
        saidas(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)   // a LG foi para standby: na Sala sobra só o "Speaker"
        assertEquals(leitura(false, "no_hdmi_output"), HdmiLink.read(app))
    }

    /** O caso de 22/12: o aparelho reiniciou com a TV em standby e nenhum aviso de HDMI saiu desde então. */
    @Test fun reinicioComATvEmStandbyNaoViraNull() {
        HdmiLink.markSeen(app)   // de antes do reinício (fica guardado)
        saidas(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
        assertEquals(leitura(false, "no_hdmi_output"), HdmiLink.read(app))
    }

    /** TV com Android embutido: nunca tem saída HDMI (só ARC para o receiver) e o alarme dela não pode ser calado. */
    @Test fun tvEmbutidaFicaNaoSei() {
        saidas(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_HDMI_ARC)
        val r = HdmiLink.read(app)
        assertEquals(leitura(null, "never_seen"), r)
        assertFalse("não sei conta como tela ligada", r.noScreen)
    }

    @Test fun vaiNoContextoENaRegra() {
        val contexto = CodeSource.file("ObserverTv.kt").readText()
        assertTrue(".put(\"hdmi_on\", hdmi.on ?: org.json.JSONObject.NULL)" in contexto)
        assertTrue(".put(\"hdmi_why\", hdmi.why)" in contexto)
        val quadros = CodeSource.file("DesempenhoTv.kt").readText()
        val descarta = quadros.indexOf("if (semTela || HdmiLink.read(app).noScreen)")
        assertTrue("descarta antes de publicar", descarta in 0 until quadros.indexOf("ObserverStore.onPublish(ObserverCore.Signal.SLOW_FRAMES_PCT"))
        assertTrue("obsSemTela = HdmiLink.read(app).noScreen" in quadros)
    }
}
