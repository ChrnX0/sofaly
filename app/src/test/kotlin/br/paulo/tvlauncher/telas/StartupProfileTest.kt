package br.paulo.tvlauncher.telas

import android.content.Intent
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.ConfigLauncherActivity
import br.paulo.tvlauncher.MainActivity
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Perfil de abertura gerado (04/12/2026). Não há emulador de TV que rode aqui (sem KVM), então o Robolectric abre o app
 * e a HOME como no teste de telas, e as classes que o processo carregou nesse caminho viram o perfil de abertura:
 * `startup-prof.txt` (o R8 põe essas classes no começo do dex: menos páginas lidas do disco na abertura a frio) e
 * `libraries-prof.txt` (métodos quentes das bibliotecas que a HOME e as Configurações usam; o baseline-prof.txt traz
 * o uso real da Sala, ver docs/real-use-profile.md). Só roda com `-Ptelas -PstartupProfile`, depois de um `assembleRelease` (filtra pelo mapping.txt do R8); regenerar depois de mudança grande na
 * abertura e commitar os dois arquivos de app/src/main/baselineProfiles/.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class StartupProfileTest {
    @Test fun gerar() {
        assumeTrue("só com -PstartupProfile", System.getProperty("perfil.inicio") == "true")
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        val app = RuntimeEnvironment.getApplication()
        br.paulo.tvlauncher.home.SplashOverlay.setEnabled(app, false)

        // Abertura: o app (já criado pelo Robolectric) e a HOME até assentar.
        val home = Robolectric.buildActivity(MainActivity::class.java).setup()
        ShadowLooper.idleMainLooper(3000, TimeUnit.MILLISECONDS)
        Class.forName(MarcaHome::class.java.name)

        // Depois: as Configurações (só entram no perfil quente, não no de abertura).
        val cfg = Robolectric.buildActivity(ConfigLauncherActivity::class.java, Intent(app, ConfigLauncherActivity::class.java)).setup()
        ShadowLooper.idleMainLooper(2000, TimeUnit.MILLISECONDS)
        Class.forName(MarcaConfig::class.java.name)
        cfg.pause().stop().destroy(); home.pause().stop().destroy()
        val log = File(System.getProperty("perfil.inicio.log")!!)
        val mapping = File(System.getProperty("perfil.inicio.mapping")!!)
        check(mapping.isFile) { "falta $mapping: rode ./gradlew :app:assembleRelease antes" }
        val apk = StartupProfile.classesDoApk(mapping)
        val abertura = StartupProfile.classesAte(log, MarcaHome::class.java.name, apk)
        val todas = StartupProfile.classesAte(log, MarcaConfig::class.java.name, apk)

        val pasta = File(System.getProperty("perfil.inicio.pasta")!!)
        StartupProfile.gravar(pasta, abertura, todas)
        println("PERFIL abertura=${abertura.size} todas=${todas.size} em $pasta")
    }

    /** Marcas no log de carga: cada uma é carregada no ponto que separa as fases. */
    object MarcaHome
    object MarcaConfig
}
