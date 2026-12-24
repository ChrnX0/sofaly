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

    /** As respostas na ordem; null = a conexão cai. */
    private fun roteiro(vararg r: Pair<Int, String>?): () -> Int {
        var i = 0
        RedeDeTeste.ligarComCodigo { r.getOrNull(i++) ?: throw IOException("a conexão caiu") }
        return { i }
    }

    @Test fun oneDriveSegueDoPedacoQueJaChegou() {
        val pedidos = roteiro(null, 416 to "{}", 200 to """{"nextExpectedRanges":["${CloudCopyRules.PEDACO}-"]}""", 201 to "{}")
        RecordingCloudCopy.enviarOneDrive("https://envio.invalid/s", total, arquivo())
        assertEquals("caiu, recusou, situação, 2º pedaço", 4, pedidos())
    }

    @Test fun oneDriveComOutroBuracoFalha() {
        roteiro(416 to "{}", 200 to """{"nextExpectedRanges":["0-"]}""")
        assertThrows(IOException::class.java) { RecordingCloudCopy.enviarOneDrive("https://envio.invalid/s", total, arquivo()) }
    }

    @Test fun dropboxSegueDoPedacoQueJaChegou() {
        val pedidos = roteiro(null, 409 to """{"error_summary":"incorrect_offset/.","error":{".tag":"incorrect_offset","correct_offset":${CloudCopyRules.PEDACO}}}""", 200 to "null")
        RecordingCloudCopy.enviarDropbox({ mapOf("Dropbox-API-Arg" to it) }, "s1", total, arquivo())
        assertEquals("caiu, já tinha, 2º pedaço", 3, pedidos())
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
