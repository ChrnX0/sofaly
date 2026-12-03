package br.paulo.tvlauncher.telas

import android.app.Activity
import android.content.Intent
import android.view.KeyEvent
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.CasaActivity
import br.paulo.tvlauncher.ConfigLauncherActivity
import br.paulo.tvlauncher.FilmesActivity
import br.paulo.tvlauncher.MidiaRedeActivity
import br.paulo.tvlauncher.PlacarActivity
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

/**
 * Cada elemento que o controle alcança leva um nome no PRÓPRIO nó de acessibilidade (caça de 03/12/2026: na árvore de
 * acessibilidade da Sala, os 7 cartões de "Como esta TV está indo", os pôsteres de Filmes, os botões da ficha, as linhas
 * de Assistir > Rede, as pílulas "Conversa com" das Configurações e os cartões da Casa vinham com texto e descrição
 * vazios, e o TalkBack não lia nada). A régua é a [LeitorTela.semNomeNoNo]: não junta os textos dos filhos, porque o nó
 * vazio é o que a TV entrega.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class NodeNamesScreenTest {

    private fun esperar(ms: Long) {
        repeat((ms / 100).toInt()) { Thread.sleep(100); ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS) }
    }

    private fun conferir(nome: String, cls: Class<out Activity>, dados: String? = null, teclas: List<Int> = emptyList(),
                         extras: (Intent) -> Unit = {}) {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        val app = RuntimeEnvironment.getApplication()
        if (dados != null) DadosDeTeste.preparar(app, dados, "pt")
        try {
            val ctl = Robolectric.buildActivity(cls, Intent(app, cls).also(extras)).setup()
            val a = ctl.get()
            esperar(2500)
            val semNome = LinkedHashSet<String>()
            semNome += LeitorTela.semNomeNoNo(a.window.decorView).map { "$nome: $it" }
            for (k in teclas) {
                a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, k)); a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, k))
                esperar(1500)
                semNome += LeitorTela.semNomeNoNo(a.window.decorView).map { "$nome (depois da tecla $k): $it" }
            }
            ctl.pause().stop().destroy()
            assertEquals("Elementos sem nome no nó (o TalkBack não lê nada):\n" + semNome.joinToString("\n"), emptyList<String>(), semNome.toList())
        } finally { if (dados != null) DadosDeTeste.limpar() }
    }

    @Test fun placar() = conferir("Como esta TV está indo", PlacarActivity::class.java)

    /** A grade de pôsteres e, com OK no primeiro, a ficha do filme (botões da coluna da esquerda). */
    @Test fun filmesEFicha() = conferir("Filmes", FilmesActivity::class.java, "FilmesActivity", listOf(KeyEvent.KEYCODE_DPAD_CENTER))

    @Test fun series() = conferir("Séries", br.paulo.tvlauncher.SeriesActivity::class.java, "SeriesActivity", listOf(KeyEvent.KEYCODE_DPAD_CENTER))

    @Test fun assistirRede() = conferir("Assistir > Rede", MidiaRedeActivity::class.java)

    @Test fun casa() = conferir("Casa", CasaActivity::class.java, "CasaActivity")

    /** A grade de portas (sem aba pedida): as pílulas Buscar e Modo do topo. */
    @Test fun configuracoes() = conferir("Configurações", ConfigLauncherActivity::class.java)

    @Test fun configuracoesFamilia() = conferir("Configurações > Família", ConfigLauncherActivity::class.java) {
        it.putExtra(ConfigLauncherActivity.EXTRA_ABA, 2)
    }

    @Test fun configuracoesAcessoRemoto() = conferir("Configurações > Acesso remoto", ConfigLauncherActivity::class.java) {
        it.putExtra(ConfigLauncherActivity.EXTRA_ABA, ConfigLauncherActivity.ABA_REMOTO)
    }
}
