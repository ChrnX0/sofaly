package br.paulo.tvlauncher.telas

import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.MainActivity
import br.paulo.tvlauncher.home.SplashOverlay
import br.paulo.tvlauncher.settings.Extras
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/**
 * Disco e rede na thread da tela no caminho da HOME (caça de ANR/StrictMode, 04/12/2026). O StrictMode só vê isso num
 * build debug, numa TV, com alguém lendo o logcat. Aqui um SecurityManager (o Java o chama a cada arquivo aberto, lido,
 * gravado ou apagado e a cada conexão) anota o que a thread da tela faz enquanto a HOME abre, fica parada até o
 * descanso entrar e volta de uma pausa. Conta só o que o NOSSO código pede direto ao Java (java.io, java.nio, kotlin.io,
 * java.net); fontes, ICU, classes e o próprio Robolectric são do ambiente e ficam de fora ([VigiaDisco.RUIDO]).
 *
 * Achou na 1ª vez (corrigidos no mesmo PR): a trava + leitura do vigia-atualizacao.txt no 1º onCreate da HOME (que nunca
 * é bloqueada), o contas.json a cada onResume (pílula de vencimento) e a data do ultimo.json ao desenhar o Continuar.
 * commit() de preferências na thread da tela também falha (nenhum hoje). O descanso não tocou o disco na thread da tela. Ficam só os de [VigiaDisco.PERMITIDOS], cada um com o motivo.
 * O vigia é o [VigiaDisco] (também no DiscoNasTelasTest).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class DiscoNaTelaTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @After fun limpa() { VigiaDisco.desligar(); Extras.prefs(app).edit().clear().commit() }

    @Test fun homeDescansoEVoltaSemDiscoNaThreadDaTela() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        SplashOverlay.setEnabled(app, false)
        System.setProperty("https.proxyHost", "127.0.0.1"); System.setProperty("https.proxyPort", "9")
        val v = VigiaDisco.ligar()

        val c = Robolectric.buildActivity(MainActivity::class.java).setup()
        repeat(6) { Thread.sleep(100); ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS) }
        val abrir = v.colher()

        c.get().cruz?.requestFocus()
        ShadowLooper.idleMainLooper(140, TimeUnit.SECONDS)   // padrão: o descanso entra com 2 min parada
        val descansando = c.get().dimmer.ativo
        val descanso = v.colher()

        c.pause(); ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS); c.resume()
        repeat(4) { Thread.sleep(100); ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS) }
        val voltar = v.colher()
        val commits = HashMap(v.commits)

        assertTrue("o descanso não entrou: a 2ª fase não provaria nada", descansando)
        assertTrue("commit() de preferências na thread da tela (use apply ou Fundo):\n" + commits.entries.joinToString("\n") { "  ${it.key}: ${it.value}" }, commits.isEmpty())
        val falhas = listOf("abrir a HOME" to abrir, "descanso" to descanso, "voltar à HOME" to voltar)
            .map { (fase, m) -> fase to VigiaDisco.naoPermitidos(m) }.filter { it.second.isNotEmpty() }
        assertTrue("Disco/rede na thread da tela (leve para Fundo.rodar ou, se não der, ponha em PERMITIDOS com o motivo):\n" +
            falhas.joinToString("\n") { (fase, m) -> "$fase:\n" + VigiaDisco.relato(m) }, falhas.isEmpty())
        c.pause().stop().destroy()
    }
}
