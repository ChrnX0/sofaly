package br.paulo.tvlauncher

import android.content.Context
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * A vigia de atualização marca `registroPendente` quando a versão cai demais. Antes, o registro no painel falhando
 * (disco, prefs) era engolido e a marca saía mesmo assim: a queda sumia do painel para sempre. Agora a marca só sai
 * quando o registro foi gravado, e o relógio de 10 min tenta de novo. Caminho real: avisarSePendente lê o arquivo de
 * estado, chama o registro e regrava o arquivo; só o registro do painel é trocado para poder falhar de propósito.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class VigiaRegistroPendenteTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    private val arquivo get() = File(ctx.filesDir, "vigia-atualizacao.txt")

    /**
     * O LauncherApp.onCreate do Robolectric já disparou VigiaAtualizacao.aoIniciar em segundo plano (Fundo): ele lê e
     * regrava este mesmo arquivo. Sem esperar, a escrita do teste (sem a trava) corria com ele e a marca sumia.
     * Espera só essa tarefa: o Fundo.escopo é estático e, no mesmo sandbox, traz tarefas de outras classes de teste
     * (sleeps de 10 s, laços), que estouravam o tempo conforme a ordem das classes (15/12/2026).
     */
    private fun esperarFundo() = runBlocking {
        VigiaAtualizacao.inicio?.let { withTimeout(10_000) { it.join() } }
    }

    private fun pendente() {
        esperarFundo()
        arquivo.writeText(VigiaRegras.paraTexto(VigiaRegras.Estado(pausaPor = 123L, registroPendente = true)))
    }
    private fun estado() = VigiaRegras.deTexto(arquivo.readText())

    @Test fun registroGravadoLimpaAMarca() {
        pendente()
        var chamadas = 0
        val ok = VigiaAtualizacao.avisarSePendente(ctx) { _, _, _, _ -> chamadas++ }
        assertEquals(1, chamadas)
        assertTrue(ok)
        assertFalse(estado().registroPendente)
    }

    @Test fun registroQueFalhaMantemAMarcaEDevolveFalso() {
        pendente()
        val ok = VigiaAtualizacao.avisarSePendente(ctx) { _, _, _, _ -> throw IllegalStateException("disco cheio") }
        assertFalse("ainda há registro pendente", ok)
        assertTrue("a marca precisa ficar para a próxima tentativa", estado().registroPendente)
    }

    @Test fun naProximaTentativaOQueFalhouEGravado() {
        pendente()
        VigiaAtualizacao.avisarSePendente(ctx) { _, _, _, _ -> throw IllegalStateException("disco cheio") }
        val textos = mutableListOf<String>()
        val ok = VigiaAtualizacao.avisarSePendente(ctx) { _, _, acao, _ -> textos += acao }
        assertTrue(ok)
        assertEquals(1, textos.size)
        assertFalse(estado().registroPendente)
    }
}
