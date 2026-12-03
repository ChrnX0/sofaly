package br.paulo.tvlauncher.telas

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import android.view.KeyEvent
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.BoasVindasActivity
import br.paulo.tvlauncher.ConfigLauncherActivity
import br.paulo.tvlauncher.family.CuidarDeLongeTv
import br.paulo.tvlauncher.CuidarTelaActivity
import br.paulo.tvlauncher.MainActivity
import br.paulo.tvlauncher.PrevisaoActivity
import br.paulo.tvlauncher.family.CuidarDeLonge
import br.paulo.tvlauncher.screensaver.SleepingHome
import br.paulo.tvlauncher.weather.Forecast
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import org.junit.After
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

/**
 * Capturas da página da Play Store (03/12/2026). As mesmas telas das fotos do teste de telas, mas com uma hora de
 * verdade: o relógio do Robolectric começa em 0 (quinta, 1 de janeiro, 12:00 em inglês e 00:00 em português), e na
 * página pública isso parece defeito. Aqui o relógio vai para sábado, 21/11/2026, 10:30, antes de abrir cada tela: a
 * previsão fixa do [ClimaTelaTest] é desse dia e começa às 11:00 (as horas vêm de 12:00 em diante, chuva às 15:00).
 * A primeira tentativa foi 20:30, mas o descanso dizia "8:30" com "guarda-chuva às 15:00" e as horas a partir do meio-dia.
 *
 * Só desenha, não confere nada (a régua de acessibilidade é do TelasTest e dos outros). Só roda com
 * -Ptelas -PlojaPlay (ou o "Telas" à mão com loja=true): fotos em app/build/telas/play-store/<língua>/, com os
 * nomes de /mnt/project-files/play-loja/capturas-tv/.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34])
class PlayStoreShotsTest {
    @Config(qualifiers = "en-w960dp-h540dp-land-television-xhdpi")
    @Test fun ingles() = fotografar("en")

    @Config(qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
    @Test fun portugues() = fotografar("pt")

    @After fun limpar() { Forecast.dadosDeTeste = null; PrevisaoActivity.dadosDeTeste = null }

    private lateinit var saida: File

    private fun fotografar(lingua: String) {
        assumeTrue("só com -PlojaPlay", System.getProperty("telas.loja") == "true")
        saida = File("build/telas/play-store/$lingua").apply { mkdirs() }
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        // Hora do relógio de parede do Android (TextClock, data): a sombra do Robolectric. Fixa antes de cada tela.
        val hora = LocalDateTime.of(2026, 11, 21, 10, 30).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        SystemClock.setCurrentTimeMillis(hora)
        val app = RuntimeEnvironment.getApplication()
        br.paulo.tvlauncher.home.SplashOverlay.setEnabled(app, false)
        br.paulo.tvlauncher.home.LayoutHome.definirIconesCruz(app, br.paulo.tvlauncher.home.IconeCruz.Estilo.LINHA)

        semRede { tela(MainActivity::class.java, "1-tela-inicial", home = true) }
        descanso("2-descanso", linha = 0)
        clima("3-clima")
        tela(BoasVindasActivity::class.java, "4-para-quem-e-a-tv")
        cuidar("5-cuidar-de-longe")
        tela(ConfigLauncherActivity::class.java, "6-configuracoes")
    }

    private fun salvar(a: Activity, nome: String) {
        val raiz = a.window.decorView
        val foto = Bitmap.createBitmap(raiz.width, raiz.height, Bitmap.Config.ARGB_8888)
        raiz.draw(Canvas(foto))
        File(saida, "$nome.png").outputStream().use { foto.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun esperar(ms: Long = 100) { Thread.sleep(ms); ShadowLooper.idleMainLooper(ms, TimeUnit.MILLISECONDS) }

    /** Como o TelasTest.medir: espera as voltas da HOME e o foco, e fotografa. */
    private fun tela(cls: Class<out Activity>, nome: String, home: Boolean = false) {
        val a = Robolectric.buildActivity(cls, Intent(RuntimeEnvironment.getApplication(), cls)).setup().get()
        if (home) repeat(10) { esperar(100) }
        for (volta in 0 until 20) { if (a.window.decorView.findFocus() != null) break; esperar(100) }
        ShadowLooper.idleMainLooper()
        salvar(a, nome)
        a.finish()
    }

    /** A HOME sem rede (como no TelasTest): o tempo não chega no meio da foto. */
    private fun semRede(bloco: () -> Unit) {
        val chaves = listOf("https.proxyHost", "https.proxyPort", "http.proxyHost", "http.proxyPort")
        val antes = chaves.associateWith { System.getProperty(it) }
        br.paulo.tvlauncher.weather.ClimaMet.esquecerCache(); br.paulo.tvlauncher.weather.WeatherApiSource.esquecerCache(); br.paulo.tvlauncher.weather.OpenModelsSource.esquecerCache()
        System.setProperty("https.proxyHost", "127.0.0.1"); System.setProperty("https.proxyPort", "9")
        System.setProperty("http.proxyHost", "127.0.0.1"); System.setProperty("http.proxyPort", "9")
        try { bloco() } finally { for ((k, v) in antes) if (v == null) System.clearProperty(k) else System.setProperty(k, v) }
    }

    /** Como o SleepingHomeTelaTest.andar: a faixa de baixo até a [linha] pedida. */
    private fun descanso(nome: String, linha: Int) {
        Forecast.dadosDeTeste = ClimaTelaTest().previsao()
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        android.provider.Settings.Global.putFloat(a.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        // O jeito DE FÁBRICA (cartão ao lado da hora, #1127). A 1ª versão fixava CLASSIC, o descanso de antes, e o Paulo
        // viu na loja "o descanso não é mais esse" (03/12/2026).
        val s = SleepingHome(a)
        a.setContentView(s.montar(), FrameLayout.LayoutParams(-1, -1))
        fun linhas(): Int = (a.window.decorView as ViewGroup).findViewById<ViewGroup>(android.R.id.content)?.let { contar(it) } ?: 0
        repeat(150) { if (linha > 0 && linhas() < 5) esperar(100) }
        repeat(30) { esperar(100) }
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
        repeat(linha) { s.tecla(); s.mover(1); ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS) }
        salvar(a, nome)
        s.soltar(); a.finish()
        Forecast.dadosDeTeste = null
    }

    private fun contar(v: ViewGroup): Int {
        if (v is FrameLayout && v.clipChildren && v.childCount >= 2 && v.tag == SleepingHome.TAG_JANELA) return v.childCount
        for (i in 0 until v.childCount) (v.getChildAt(i) as? ViewGroup)?.let { val n = contar(it); if (n > 0) return n }
        return 0
    }

    /** Como o ClimaTelaTest.andar: a página das horas (↓ uma vez). */
    private fun clima(nome: String) {
        PrevisaoActivity.dadosDeTeste = ClimaTelaTest().previsao()
        val a = Robolectric.buildActivity(PrevisaoActivity::class.java).setup().get()
        val carregando = a.getString(br.paulo.tvlauncher.resources.R.string.pv_carregando)
        fun montando(): Boolean = a.window.decorView.findFocus()?.let { (it as? android.widget.TextView)?.text?.toString() == carregando } ?: true
        repeat(150) { if (montando()) esperar(100) }
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
        a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)); a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_DOWN))
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
        salvar(a, nome)
        a.finish()
        PrevisaoActivity.dadosDeTeste = null
    }

    /** Como o CuidarTelaTest: a pergunta do consentimento, com o lembrete das 20:00 (Ana Beatriz e o remédio são fictícios). */
    private fun cuidar(nome: String) {
        val app = RuntimeEnvironment.getApplication()
        CuidarDeLongeTv.mudar(app) {
            CuidarDeLonge.consentir(CuidarDeLonge.Config(nome = "Ana Beatriz", aparelhos = listOf("abc"),
                avisos = CuidarDeLonge.Aviso.values().toSet(),
                lembretes = listOf(CuidarDeLonge.Lembrete(1, 20, 0, CuidarDeLonge.TODO_DIA, "Remédio da pressão (1 comprimido)"))), 1L)
        }
        val intent = Intent(app, CuidarTelaActivity::class.java).putExtra(CuidarTelaActivity.EXTRA_MODO, CuidarTelaActivity.MODO_CONSENTIMENTO)
            .putExtra(CuidarTelaActivity.EXTRA_CHAVE, "1@20261121").putExtra(CuidarTelaActivity.EXTRA_TEXTO, "Remédio da pressão (1 comprimido)")
            .putExtra(CuidarTelaActivity.EXTRA_MOMENTO, 1L)
        val a: Activity = Robolectric.buildActivity(CuidarTelaActivity::class.java, intent).setup().get()
        ShadowLooper.idleMainLooper()
        salvar(a, nome)
        a.finish()
    }
}
