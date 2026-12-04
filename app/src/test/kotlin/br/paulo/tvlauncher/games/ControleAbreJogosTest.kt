package br.paulo.tvlauncher.games

import android.hardware.input.InputManager
import android.view.InputDevice
import br.paulo.tvlauncher.AppContext
import br.paulo.tvlauncher.AppIdentity
import br.paulo.tvlauncher.TvScreens
import br.paulo.tvlauncher.privilege.JanelaNaFrente
import br.paulo.tvlauncher.settings.Extras
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * "Ligar um controle de videogame abre a tela Jogos" (checklist 269/533, 04/12/2026), sem TV: o sistema avisa que um
 * aparelho de entrada chegou e o [JogosTv] abre a Jogos só com a chave ligada, um GAMEPAD de verdade (externo, não
 * virtual, não teclado) e a NOSSA HOME na frente. O aviso do sistema é chamado à mão (o Robolectric guarda o aparelho,
 * mas não avisa os ouvintes).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class ControleAbreJogosTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @Before fun prepara() {
        AppContext.app = app
        // O mesmo caminho do serviço de acessibilidade quando a nossa HOME abre.
        JanelaNaFrente.apareceu(app.packageName, AppIdentity.className("MainActivity"))
        JogosTv.iniciarControles(app)
    }

    @After fun limpa() {
        JogosTv.pararControles()
        // Os setters são privados: zera por reflexão para o próximo teste começar limpo.
        for (n in listOf("pacote", "classe"))
            JanelaNaFrente::class.java.getDeclaredField(n).apply { isAccessible = true }.set(JanelaNaFrente, null)
        Extras.prefs(app).edit().clear().commit()
    }

    private fun chave(ligada: Boolean) =
        Extras.prefs(app).edit().putBoolean(Extras.Chave.CONTROLE_ABRE_JOGOS.name, ligada).commit()

    /** InputDevice.Builder é escondido no SDK, mas existe na imagem do Android 14 que o Robolectric usa. */
    private fun aparelho(id: Int, nome: String, fontes: Int, externo: Boolean = true,
                         teclado: Int = InputDevice.KEYBOARD_TYPE_NON_ALPHABETIC): InputDevice {
        val b = Class.forName("android.view.InputDevice\$Builder").getConstructor().newInstance()
        fun set(m: String, t: Class<*>, v: Any) { b.javaClass.getMethod(m, t).invoke(b, v) }
        set("setId", Int::class.javaPrimitiveType!!, id)
        set("setName", String::class.java, nome)
        set("setSources", Int::class.javaPrimitiveType!!, fontes)
        set("setExternal", Boolean::class.javaPrimitiveType!!, externo)
        set("setKeyboardType", Int::class.javaPrimitiveType!!, teclado)
        return b.javaClass.getMethod("build").invoke(b) as InputDevice
    }

    /** Liga o aparelho e devolve a tela que abriu (null = nenhuma). */
    private fun ligar(d: InputDevice): String? {
        shadowOf(app.getSystemService(InputManager::class.java)).addInputDevice(d)
        val f = JogosTv::class.java.getDeclaredField("ouvinte").apply { isAccessible = true }
        (f.get(JogosTv) as InputManager.InputDeviceListener).onInputDeviceAdded(d.id)
        return shadowOf(app).nextStartedActivity?.component?.className
    }

    private val gamepad get() = aparelho(41, "Xbox Wireless Controller", InputDevice.SOURCE_GAMEPAD or InputDevice.SOURCE_JOYSTICK)

    @Test fun desligadaDeFabricaNaoAbre() {
        assertEquals(false, Extras.ligado(app, Extras.Chave.CONTROLE_ABRE_JOGOS))
        assertNull(ligar(gamepad))
    }

    @Test fun ligadaComAHomeNaFrenteAbreJogos() {
        chave(true)
        val tela = ligar(gamepad)
        assertNotNull(tela)
        assertEquals(TvScreens.GAMES, tela!!.substringAfterLast('.'))
    }

    @Test fun naoTiraNinguemDeUmApp() {
        chave(true)
        JanelaNaFrente.apareceu("com.netflix.ninja", "com.netflix.ninja.MainActivity")
        assertNull(ligar(gamepad))
    }

    @Test fun tecladoControleRemotoEVirtualNaoContam() {
        chave(true)
        // Teclado com touchpad (se diz joystick por causa da roda): não é controle.
        assertNull(ligar(aparelho(42, "Logitech K400 Plus", InputDevice.SOURCE_KEYBOARD or InputDevice.SOURCE_JOYSTICK,
            teclado = InputDevice.KEYBOARD_TYPE_ALPHABETIC)))
        // O controle remoto da TV (interno, só teclas).
        assertNull(ligar(aparelho(43, "Remote", InputDevice.SOURCE_KEYBOARD or InputDevice.SOURCE_DPAD, externo = false)))
        // Gamepad virtual (o do app do celular, por exemplo).
        assertNull(ligar(aparelho(44, "virtual-gamepad", InputDevice.SOURCE_GAMEPAD)))
    }

    @Test fun semOCardJogosNaoAbre() {
        chave(true)
        Extras.prefs(app).edit().putBoolean(Extras.Chave.CARD_JOGOS.name, false).commit()
        assertNull(ligar(gamepad))
    }
}
