package br.paulo.tvlauncher.home

import android.content.Intent
import br.paulo.tvlauncher.listen.OuvirEstado
import br.paulo.tvlauncher.listen.TocandoAgoraTv
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/**
 * Vazamento da HOME recriada (04/12/2026): as correções que ficavam atrás do EXTRAS home_leak viraram o padrão em 08/12, depois
 * que 6 recriações da HOME na Sala (v492092) não deixaram tela presa (LeakWatch). Voz, vídeo de fundo e o vigia do Tocando
 * agora usam o Context da aplicação (outro processo ou o sistema guardam o binder deles); o vigia, solto, não avisa mais
 * ninguém e sai do receiver.
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34])
class HomeAppContextTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @Test fun vozVideoEVigiaUsamOContextDaAplicacao() {
        for (f in listOf("PrevisaoActivity.kt", "ModoSimplesActivity.kt"))
            assertTrue(f, br.paulo.tvlauncher.CodeSource.file(f).readText().contains("TextToSpeech(applicationContext)"))
        assertTrue(br.paulo.tvlauncher.CodeSource.file("VideoLayer.kt").readText().contains("ExoPlayer.Builder(context.applicationContext)"))
        assertTrue(br.paulo.tvlauncher.CodeSource.file("HomePillTasks.kt").readText().contains("TocandoAgoraTv.Vigia(a.applicationContext)"))
    }

    @Test fun vigiaSoltoNaoAvisaENemFicaNoReceiver() {
        var avisos = 0
        val v = TocandoAgoraTv.Vigia(app) { avisos++ }
        v.ligar()   // sem a chave do Tocando agora: só o receiver do nosso som e um aviso na hora
        val depoisDeLigar = avisos
        app.sendBroadcast(Intent(OuvirEstado.ACAO_MUDOU).setPackage(app.packageName))
        ShadowLooper.idleMainLooper(400, TimeUnit.MILLISECONDS)
        assertEquals("ligado, o nosso som avisa", depoisDeLigar + 1, avisos)

        v.soltar()
        val receivers = shadowOf(app).registeredReceivers.filter { it.intentFilter.hasAction(OuvirEstado.ACAO_MUDOU) }
        assertTrue("solto, sai do receiver: $receivers", receivers.isEmpty())
        val campo = v.javaClass.getDeclaredField("aoMudar").apply { isAccessible = true }
        assertNull("solto, esquece quem pediu o aviso (o binder que sobrar segura um objeto vazio)", campo.get(v))
        app.sendBroadcast(Intent(OuvirEstado.ACAO_MUDOU).setPackage(app.packageName))
        ShadowLooper.idleMainLooper(400, TimeUnit.MILLISECONDS)
        assertEquals(depoisDeLigar + 1, avisos)
    }
}
