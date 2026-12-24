package br.paulo.tvlauncher

import android.app.Application
import android.net.Uri
import br.paulo.tvlauncher.home.AppChannels
import br.paulo.tvlauncher.home.BarCovers
import java.io.ByteArrayInputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * A mesma capa pedida duas vezes com a busca em curso (a cruz redesenhada, a vitrine que some e volta): uma busca só, e
 * os DOIS desenhos recebem a imagem. Antes o segundo, que é o que está na tela, ficava com o ícone do app (24/12/2026).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
class CapaDeCanalParaTodosTest {
    /** PNG de 1 x 1 pronto: o que importa aqui é a entrega, não o desenho. */
    private fun png(): ByteArray = java.util.Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==")

    @Test fun quemPedeNoMeioDaBuscaTambemRecebe() {
        val app = RuntimeEnvironment.getApplication()
        val uri = "content://com.exemplo.app/capa/1"
        val solta = CountDownLatch(1); val abriu = CountDownLatch(1)
        val buscas = AtomicInteger(); val bytes = png()
        shadowOf(app.contentResolver).registerInputStreamSupplier(Uri.parse(uri)) {
            buscas.incrementAndGet(); abriu.countDown(); solta.await(20, TimeUnit.SECONDS); ByteArrayInputStream(bytes)
        }
        val primeiro = CountDownLatch(1); val segundo = CountDownLatch(1)
        AppChannels.pedirCapa(app, uri, 240) { primeiro.countDown() }
        assertTrue("a busca começou", abriu.await(20, TimeUnit.SECONDS))
        AppChannels.pedirCapa(app, uri, 240) { segundo.countDown() }
        solta.countDown()
        assertTrue("o primeiro recebeu a capa", primeiro.await(20, TimeUnit.SECONDS))
        assertTrue("quem pediu no meio também recebeu", segundo.await(5, TimeUnit.SECONDS))
        assertEquals("uma busca só", 1, buscas.get())
    }

    private fun cartao(id: Long, poster: String?) = AppChannels.Card(id, "com.exemplo.app", "Canal", "Filme $id", "", poster, null)

    /** A cruz é remontada a cada minuto: o cartão que não mudou guarda o desenho; o que saiu da barra é solto. */
    @Test fun mesmaCapaEntreAtualizacoes() {
        val app = RuntimeEnvironment.getApplication()
        val capas = BarCovers()
        val um = capas.atualizar { capas.de(app, cartao(1, null), null) }
        assertSame("nada mudou: o mesmo desenho", um, capas.atualizar { capas.de(app, cartao(1, null), null) })
        val outro = capas.atualizar { capas.de(app, cartao(1, "content://com.exemplo.app/outra"), null) }
        assertNotSame("o app trocou a capa: desenho novo", um, outro)
        capas.atualizar { }
        assertNotSame("saiu da barra e voltou: não ficou preso na memória", outro,
            capas.atualizar { capas.de(app, cartao(1, "content://com.exemplo.app/outra"), null) })
    }

    /** A capa que não veio (sem internet) é pedida de novo na próxima atualização, mesmo com o desenho guardado. */
    @Test fun capaQueFalhouEPedidaDeNovo() {
        val app = RuntimeEnvironment.getApplication()
        val uri = "content://com.exemplo.app/capa/falha"
        val buscas = AtomicInteger(); val bytes = png()
        val duas = CountDownLatch(2)
        shadowOf(app.contentResolver).registerInputStreamSupplier(Uri.parse(uri)) {
            val n = buscas.incrementAndGet(); duas.countDown()
            if (n == 1) throw IllegalStateException("sem rede") else ByteArrayInputStream(bytes)
        }
        val capas = BarCovers()
        val fim = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
        // cada volta é uma atualização da cruz; a 1ª busca falha e uma das seguintes tem de buscar de novo
        while (duas.count > 0 && System.nanoTime() < fim) {
            capas.atualizar { capas.de(app, cartao(2, uri), null) }
            Thread.sleep(20)
        }
        assertEquals("a capa que falhou foi pedida de novo", 0L, duas.count)
    }
}
