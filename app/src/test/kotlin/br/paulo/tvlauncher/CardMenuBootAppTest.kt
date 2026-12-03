package br.paulo.tvlauncher

import br.paulo.tvlauncher.home.CardMenu
import br.paulo.tvlauncher.home.StartupApp
import br.paulo.tvlauncher.settings.Extras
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
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * "Abrir ao ligar" do menu do card (caça 03/12/2026): era um segundo sistema (prefs launch_on_boot + boot_app_delay/
 * boot_app_wake que nada mais gravava), então abria sempre depois de 1 s e nunca ao acordar. Agora é a MESMA escolha de
 * Ajustes > Ao ligar a TV (StartupApp): uma só chave, com a espera e o "também ao acordar" de lá.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class CardMenuBootAppTest {
    private val ctx get() = RuntimeEnvironment.getApplication()
    private val legado get() = ctx.getSharedPreferences("launch_on_boot", android.content.Context.MODE_PRIVATE)

    @Before fun prepara() { AppContext.app = ctx }
    @After fun limpa() { Extras.prefs(ctx).edit().clear().commit(); legado.edit().clear().commit() }

    @Test fun ligarNoCardGravaAEscolhaDosAjustes() {
        CardMenu.setBootApp(ctx, "com.netflix.ninja")
        assertEquals("com.netflix.ninja", StartupApp.choice(ctx))
        assertTrue(CardMenu.isBootApp(ctx, "com.netflix.ninja"))
        assertFalse(CardMenu.isBootApp(ctx, "com.google.android.youtube.tv"))
        CardMenu.setBootApp(ctx, null)
        assertEquals(StartupApp.HOME, StartupApp.choice(ctx))
        assertFalse(CardMenu.isBootApp(ctx, "com.netflix.ninja"))
    }

    @Test fun escolhaFeitaNosAjustesApareceNoCard() {
        StartupApp.setChoice(ctx, "com.netflix.ninja", soPerfil = false)
        assertTrue(CardMenu.isBootApp(ctx, "com.netflix.ninja"))
    }

    @Test fun perfilComEscolhaPropriaMudaSoADele() {
        val id = br.paulo.tvlauncher.family.LocalProfileStore.add(ctx, "Bia")!!
        br.paulo.tvlauncher.family.Perfil.definirAtiva(ctx, id)
        // Sem escolha própria, o perfil herda a da TV: o card muda a da TV.
        CardMenu.setBootApp(ctx, "com.google.android.youtube.tv")
        assertEquals("com.google.android.youtube.tv", StartupApp.choiceForTv(ctx))
        assertNull(StartupApp.choiceForProfile(ctx))
        // Com escolha própria (Ajustes > Só este perfil), o card mexe na dele e a da TV fica.
        StartupApp.setChoice(ctx, StartupApp.LAST, soPerfil = true)
        CardMenu.setBootApp(ctx, "com.netflix.ninja")
        assertEquals("com.netflix.ninja", StartupApp.choiceForProfile(ctx))
        assertEquals("com.google.android.youtube.tv", StartupApp.choiceForTv(ctx))
        assertTrue(CardMenu.isBootApp(ctx, "com.netflix.ninja"))
        assertFalse("a da TV não aparece no card enquanto o perfil tem a sua", CardMenu.isBootApp(ctx, "com.google.android.youtube.tv"))
        CardMenu.setBootApp(ctx, null)
        assertEquals(StartupApp.HOME, StartupApp.choiceForProfile(ctx))
        assertEquals("com.google.android.youtube.tv", StartupApp.choiceForTv(ctx))
    }

    @Test fun migraOAppDoSistemaVelhoUmaVez() {
        legado.edit().putString("app", "com.netflix.ninja").putInt("done_boot", 7).commit()
        CardMenu.migrateLegacyBootApp(ctx)
        assertEquals("com.netflix.ninja", StartupApp.choice(ctx))
        assertNull("a pref velha some", legado.getString("app", null))
        assertFalse(legado.contains("done_boot"))
        // Rodar de novo (todo início do processo) não desfaz uma escolha feita depois nos Ajustes.
        StartupApp.setChoice(ctx, StartupApp.HOME, soPerfil = false)
        CardMenu.migrateLegacyBootApp(ctx)
        assertEquals(StartupApp.HOME, StartupApp.choice(ctx))
    }

    @Test fun escolhaDosAjustesGanhaDaVelha() {
        StartupApp.setChoice(ctx, "com.google.android.youtube.tv", soPerfil = false)
        legado.edit().putString("app", "com.netflix.ninja").commit()
        CardMenu.migrateLegacyBootApp(ctx)
        assertEquals("com.google.android.youtube.tv", StartupApp.choice(ctx))
        assertNull(legado.getString("app", null))
    }

    @Test fun naoSobraOSegundoSistema() {
        val card = CodeSource.file("CardMenu.kt").readText()
        for (f in listOf("fun takeBootApp", "fun delayMs", "fun onWake", "const val KEY_DELAY", "const val KEY_WAKE"))
            assertFalse(f, card.contains(f))
        for (f in listOf("MainActivity.kt", "HomeAmbient.kt")) {
            val src = CodeSource.file(f).readText()
            assertFalse(f, src.contains("CardMenu.takeBootApp") || src.contains("CardMenu.onWake") || src.contains("CardMenu.delayMs"))
        }
        assertTrue(CodeSource.file("LauncherApp.kt").readText().contains("CardMenu.migrateLegacyBootApp(this)"))
    }
}
