package br.paulo.tvlauncher.family

import android.content.Context
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.ListView
import br.paulo.tvlauncher.BloqueioCanaisActivity
import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.telas.ChaveiroDeTeste
import br.paulo.tvlauncher.telas.DadosDeTeste
import java.security.Security
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/** Controle parental: a TV, o celular e a troca de perfil mudam o mesmo arquivo, e nenhum desfaz o que o outro bloqueou. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class ParentalOneChangeTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()

    private val instalouChaveiro = Security.getProvider("AndroidKeyStore") == null

    @Before fun antes() = ChaveiroDeTeste.instalar()
    @After fun depois() { if (instalouChaveiro) Security.removeProvider("AndroidKeyStore") }

    private fun listas(v: View): List<ListView> = when (v) {
        is ListView -> listOf(v)
        is ViewGroup -> (0 until v.childCount).flatMap { listas(v.getChildAt(it)) }
        else -> emptyList()
    }

    private fun esperar(oQue: String, pronto: () -> Boolean) {
        val fim = System.nanoTime() + 20_000_000_000L
        while (true) {
            shadowOf(Looper.getMainLooper()).idle()
            if (pronto()) return
            assertTrue("não aconteceu: $oQue", System.nanoTime() < fim)
            Thread.sleep(20)
        }
    }

    /** A tela "Canais bloqueados" oferece o mesmo ajuste no celular: o OK na TV não desfaz o que o celular fez com ela aberta. */
    @Test fun okNaTvNaoDesfazOQueOCelularBloqueou() {
        DadosDeTeste.listaDeTv(ctx, "pt")
        val c = Robolectric.buildActivity(BloqueioCanaisActivity::class.java).setup()
        val (cats, _) = listas(c.get().window.decorView)
        esperar("as categorias na tela") { cats.adapter.count > 2 }
        // O celular liga o controle e o modo infantil e bloqueia Notícias.
        assertTrue(PlayerArmazem.definirParental(ctx, ControleParental.Regras(ligado = true, infantil = true, grupos = setOf("Notícias"))))
        cats.performItemClick(View(ctx), 1, 0)   // 0 = "Todas"; 1 = Abertos (ordem alfabética)
        esperar("o bloqueio da TV gravado") { "Abertos" in PlayerArmazem.parental(ctx).grupos }
        val r = PlayerArmazem.parental(ctx)
        assertEquals(setOf("Notícias", "Abertos"), r.grupos)
        assertTrue("o controle segue ligado", r.ligado)
        assertTrue("o modo infantil segue ligado", r.infantil)
        c.pause().stop().destroy()
    }

    @Test fun mudancasAoMesmoTempoFicamTodas() {
        val largada = CountDownLatch(1)
        (0 until 8).map { i -> thread { largada.await(); repeat(10) { n -> PlayerArmazem.mudarParental(ctx) { ControleParental.pedir(it, "canal", "c$i-$n", true) } } } }
            .also { largada.countDown() }.forEach { it.join() }
        assertEquals(80, PlayerArmazem.parental(ctx).canais.size)
    }
}
