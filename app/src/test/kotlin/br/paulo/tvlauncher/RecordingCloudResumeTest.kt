package br.paulo.tvlauncher

import android.content.Context
import br.paulo.tvlauncher.player.CloudCopyRules
import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.player.RecordingCloudCopy
import br.paulo.tvlauncher.telas.RedeDeTeste
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.util.Base64
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * A cópia da gravação para a nuvem quando a rede oscila (24/12/2026): o pedaço chegou e a resposta se perdeu. A nuvem recusa
 * o reenvio ("já tenho"), e a TV recomeçava o arquivo inteiro (GBs), até 5 vezes, e desistia.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class RecordingCloudResumeTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    private val total = CloudCopyRules.PEDACO + 100   // dois pedaços
    private fun arquivo() = ByteArrayInputStream(ByteArray(total.toInt()))

    @After fun depois() = RedeDeTeste.desligar()

    /**
     * Uma nuvem que guarda até onde recebeu. A resposta do 1º pedaço se perde (chegou, mas a TV vê a conexão cair) e o
     * reenvio do que ela já tem é recusado com [recusa]. O GET é a situação do envio (OneDrive).
     */
    private inner class Nuvem(private val recusa: (Long) -> Pair<Int, String>) {
        var recebido = 0L; var pedidos = 0
        private val fins = CloudCopyRules.pedacos(total).map { it.last + 1 }
        private var ordem = 0   // o pedaço que a TV está mandando: só passa ao próximo depois de recusado ou aceito
        fun ligar() = RedeDeTeste.ligarServidor { metodo, _ ->
            pedidos++
            when {
                metodo == "GET" -> 200 to """{"nextExpectedRanges":["$recebido-"]}""".also { ordem = 1 }
                recebido == 0L -> { recebido = fins[0]; throw IOException("a conexão caiu") }
                ordem == 0 -> recusa(recebido)
                else -> { recebido = fins[1]; 201 to "{}" }
            }
        }
        fun proximo() { ordem = 1 }
    }

    @Test fun oneDriveSegueDoPedacoQueJaChegou() {
        val n = Nuvem { 416 to "{}" }.apply { ligar() }
        RecordingCloudCopy.enviarOneDrive("https://envio.invalid/s", total, arquivo())
        assertEquals("caiu, recusou, situação, 2º pedaço", 4, n.pedidos)
        assertEquals(total, n.recebido)
    }

    @Test fun oneDriveComOutroBuracoFalha() {
        RedeDeTeste.ligarServidor { metodo, _ -> if (metodo == "GET") 200 to """{"nextExpectedRanges":["0-"]}""" else 416 to "{}" }
        assertThrows(IOException::class.java) { RecordingCloudCopy.enviarOneDrive("https://envio.invalid/s", total, arquivo()) }
    }

    @Test fun dropboxSegueDoPedacoQueJaChegou() {
        val n = Nuvem { 409 to """{"error_summary":"incorrect_offset/.","error":{".tag":"incorrect_offset","correct_offset":$it}}""" }.apply { ligar() }
        // O Dropbox-API-Arg do 2º pedaço traz o começo dele: é por aí que a nuvem de mentira sabe que a TV andou.
        RecordingCloudCopy.enviarDropbox({ arg -> if (""""offset":${CloudCopyRules.PEDACO}""" in arg) n.proximo(); mapOf("Dropbox-API-Arg" to arg) },
            "s1", total, arquivo())
        assertEquals("caiu, já tinha, 2º pedaço", 3, n.pedidos)
        assertEquals(total, n.recebido)
    }

    @Test fun respostasDeSituacao() {
        assertEquals(12345L, CloudCopyRules.proximoDoOneDrive("""{"nextExpectedRanges":["12345-55232","77829-99375"]}"""))
        assertNull(CloudCopyRules.proximoDoOneDrive("lixo"))
        assertNull("outro 409", CloudCopyRules.proximoDoDropbox("""{"error":{".tag":"closed"}}"""))
    }

    /** Sem o Keystore as contas não abrem: a cópia espera na fila sem gastar tentativa (5 soluços a descartavam). */
    @Test fun contasIlegiveisNaoGastamTentativa() {
        val b64 = Base64.getEncoder().encodeToString(ByteArray(32))
        File(PlayerArmazem.pasta(ctx), "midia.json").writeText("""{"dados":"$b64","iv":"$b64"}""")
        val c = CloudCopyRules.Copia("usb:/x", "a.ts", "conta:1", false)
        File(ctx.filesDir, "gravacoes_copias.json").writeText(CloudCopyRules.paraJson(listOf(c)))
        assertEquals(1, RecordingCloudCopy.processar(ctx, { false }) {})
        assertEquals(listOf(c), RecordingCloudCopy.fila(ctx))
    }
}
