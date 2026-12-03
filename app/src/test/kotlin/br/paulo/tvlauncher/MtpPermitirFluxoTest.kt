package br.paulo.tvlauncher

import android.content.Context
import br.paulo.tvlauncher.panel.MtpNaRede
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import kotlin.concurrent.thread

/**
 * Unidade de rede / Computadores permitidos (checklist 203, 204): o "Permitir este computador?" da TV de ponta a ponta,
 * sem a tela: a pergunta fica aberta em ConfirmacoesTv e uma thread faz o papel de quem aperta Permitir ou Negar.
 * O protocolo MTP em si está no MtpIpTest; o Windows de verdade e o desenho da pergunta não foram verificados aqui.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class MtpPermitirFluxoTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    private val permitir = MtpNaRede::class.java.getDeclaredMethod("permitir",
        Context::class.java, String::class.java, String::class.java, String::class.java).apply { isAccessible = true }

    private fun pedir(pc: String, nome: String, ip: String) = permitir.invoke(MtpNaRede, ctx, pc, nome, ip) as Boolean

    /** Alguém na frente da TV: espera a pergunta abrir e responde. Devolve o texto da pergunta. */
    private fun responder(sim: Boolean, antes: () -> Unit = {}): Thread = thread(isDaemon = true) {
        val fim = System.currentTimeMillis() + 10_000
        while (ConfirmacoesTv.atualId() == null && System.currentTimeMillis() < fim) Thread.sleep(10)
        antes()
        ConfirmacoesTv.atualId()?.let { ConfirmacoesTv.responder(it, sim) }
    }

    @Before fun limpa() { MtpNaRede.esquecerTodos(ctx) }
    @After fun fim() { MtpNaRede.esquecerTodos(ctx) }

    @Test fun computadorNovoPerguntaEPermitirGuardaOnomeEDaProximaVezEntraDireto() {
        val t = responder(true)
        assertTrue(pedir("pc-1", "DELL-5510", "192.168.0.50"))
        t.join()
        assertEquals(listOf("DELL-5510"), MtpNaRede.permitidos(ctx))
        // Conhecido: não pergunta (se perguntasse, ninguém responderia e voltaria false depois de 60 s).
        assertTrue(pedir("pc-1", "DELL-5510", "192.168.0.50"))
        assertEquals(null, ConfirmacoesTv.atual())
    }

    @Test fun negarNaoGuardaEOMesmoIpFicaEmCastigoSemPerguntarDeNovo() {
        val t = responder(false)
        assertFalse(pedir("pc-2", "NOTE-VISITA", "192.168.0.60"))
        t.join()
        assertTrue(MtpNaRede.permitidos(ctx).isEmpty())
        // Insistir logo depois: recusa na hora, sem abrir pergunta.
        assertFalse(pedir("pc-2", "NOTE-VISITA", "192.168.0.60"))
        assertEquals(null, ConfirmacoesTv.atual())
    }

    @Test fun esquecerComputadoresFazCadaUmPerguntarDeNovo() {
        val t1 = responder(true); assertTrue(pedir("pc-3", "PC-A", "192.168.0.70")); t1.join()
        assertEquals(listOf("PC-A"), MtpNaRede.permitidos(ctx))
        MtpNaRede.esquecerTodos(ctx)
        assertTrue(MtpNaRede.permitidos(ctx).isEmpty())
        val t2 = responder(true); assertTrue(pedir("pc-3", "PC-A", "192.168.0.70")); t2.join()   // perguntou de novo
        assertEquals(listOf("PC-A"), MtpNaRede.permitidos(ctx))
    }

    @Test fun esquecerComAPerguntaNaTelaNaoDeixaOComputadorEntrar() {
        val t = responder(true) { MtpNaRede.esquecerTodos(ctx) }   // "Esquecer" apertado enquanto a pergunta está aberta
        assertFalse(pedir("pc-4", "PC-B", "192.168.0.80"))
        t.join()
        assertTrue(MtpNaRede.permitidos(ctx).isEmpty())
    }

    @Test fun limiteDeCinquentaComputadores() {
        for (i in 1..50) assertTrue(responderEPedir("pc-$i", "PC-$i", "10.0.0.$i"))
        assertEquals(50, MtpNaRede.permitidos(ctx).size)
        // O 51º novo é recusado sem nem perguntar.
        assertFalse(pedir("pc-51", "PC-51", "10.0.0.51"))
        assertEquals(null, ConfirmacoesTv.atual())
    }

    private fun responderEPedir(pc: String, nome: String, ip: String): Boolean {
        val t = responder(true); val r = pedir(pc, nome, ip); t.join(); return r
    }
}
