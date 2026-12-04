package br.paulo.tvlauncher.home

import android.content.Intent
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.widget.FrameLayout
import android.widget.ImageView
import br.paulo.tvlauncher.image.Images
import br.paulo.tvlauncher.listen.OuvirEstado
import br.paulo.tvlauncher.listen.TocandoAgoraTv
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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
 * As correções candidatas do vazamento da HOME recriada (EXTRAS home_leak, 04/12/2026): o comando só aceita chaves
 * conhecidas; "imagens" tira os bitmaps da árvore morta; o Vigia do Tocando agora, solto, não avisa mais ninguém e sai do
 * receiver (o binder que o sistema ainda guardar não alcança quem pediu o aviso).
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34])
class HomeLeakFixesTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @After fun limpar() { HomeLeakFixes.comando(null) }

    @Test fun leSoChavesConhecidas() {
        assertEquals(setOf("media_session", "imagens", "tts"), HomeLeakFixes.ler(" Media_Session, nada ,imagens,TTS"))
        assertEquals(emptySet<String>(), HomeLeakFixes.ler(null))
        assertTrue(HomeLeakFixes.comando("video").startsWith("ligadas=video"))
        assertTrue(HomeLeakFixes.ligada("video"))
        assertTrue(HomeLeakFixes.comando("").startsWith("ligadas=nenhuma"))
        assertEquals(emptySet<String>(), HomeLeakFixes.ligadas)
    }

    @Test fun imagensSaemDaArvoreMorta() {
        val bmp = Images.create("teste/HomeLeakFixesTest", 4, 4, android.graphics.Bitmap.Config.ARGB_8888)
        val raiz = FrameLayout(app)
        val icone = ImageView(app).apply { setImageDrawable(BitmapDrawable(app.resources, bmp)) }
        val fundo = FrameLayout(app).apply { background = BitmapDrawable(app.resources, bmp) }
        val cor = FrameLayout(app).apply { background = ColorDrawable(0xFF000000.toInt()) }
        fundo.addView(icone); raiz.addView(fundo); raiz.addView(cor)
        assertEquals(2, HomeLeakFixes.soltarImagens(raiz))
        assertNull(icone.drawable)
        assertNull(fundo.background)
        assertNotNull("fundo de cor não é imagem: fica", cor.background)
    }

    /** "imagens" vale para toda tela que fecha (Configurações, Rádio...): o LauncherApp chama aoDestruir no onDestroy. */
    @Test fun qualquerTelaFechadaSoltaAsImagensSoComAChave() {
        fun telaComIcone(): Pair<org.robolectric.android.controller.ActivityController<android.app.Activity>, ImageView> {
            val c = org.robolectric.Robolectric.buildActivity(android.app.Activity::class.java).setup()
            val bmp = Images.create("teste/HomeLeakFixesTest", 4, 4, android.graphics.Bitmap.Config.ARGB_8888)
            val icone = ImageView(c.get()).apply { setImageDrawable(BitmapDrawable(app.resources, bmp)) }
            c.get().setContentView(FrameLayout(c.get()).apply { addView(icone) })
            return c to icone
        }
        val (sem, iconeSem) = telaComIcone()
        sem.pause().stop().destroy()
        assertNotNull("sem a chave, nada muda", iconeSem.drawable)

        HomeLeakFixes.comando("imagens")
        val (com, iconeCom) = telaComIcone()
        com.pause().stop().destroy()
        assertNull("com a chave, a tela fechada larga o bitmap (LauncherApp -> aoDestruir)", iconeCom.drawable)
    }

    @Test fun vozComAChaveUsaOContextDaAplicacao() {
        val tela = org.robolectric.Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        assertTrue("sem a chave, o jeito antigo", HomeLeakFixes.contextoDaVoz(tela) === tela)
        HomeLeakFixes.comando("tts")
        assertTrue(HomeLeakFixes.contextoDaVoz(tela) === tela.applicationContext)
        tela.finish()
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
