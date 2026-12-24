package br.paulo.onetv.celular.fluxos

import br.paulo.onetv.celular.Pareamento
import br.paulo.onetv.celular.Tvs
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import java.util.concurrent.CyclicBarrier
import kotlin.concurrent.thread

/**
 * A lista de TVs é lida, mudada e regravada pela tela (QR, esquecer, mDNS) e pelas perguntas de fundo (o nome que a TV
 * disse) ao mesmo tempo: sem uma trava, uma gravação apagava a outra (24/12/2026).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class SavedTvsConcurrencyTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val sala = Pareamento.Tv("TV", "127.0.0.1", "a".repeat(64), "", "aaaa0001", "")
    private val quarto = Pareamento.Tv("Quarto", "127.0.0.2", "b".repeat(64), "", "bbbb0002", "")

    @Before fun preparar() = FakeKeystore.install()

    @Test fun renamingInTheBackgroundDoesNotLoseATvJustSaved() {
        repeat(300) { n ->
            app.getSharedPreferences("tvs", 0).edit().clear().commit()
            Tvs.guardar(app, sala)
            val largada = CyclicBarrier(2)
            val a = thread { largada.await(); Tvs.renomear(app, sala, "Sala") }
            val b = thread { largada.await(); Tvs.guardar(app, quarto) }
            a.join(); b.join()
            assertEquals("rodada $n", setOf("Sala", "Quarto"), Tvs.lista(app).map { it.nome }.toSet())
        }
    }
}
