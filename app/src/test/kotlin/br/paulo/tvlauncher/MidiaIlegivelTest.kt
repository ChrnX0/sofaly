package br.paulo.tvlauncher

import android.util.Base64
import br.paulo.tvlauncher.player.MidiaArmazem
import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.telas.ChaveiroDeTeste
import java.io.File
import java.security.Security
import org.json.JSONObject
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
import org.robolectric.shadows.ShadowLog

/**
 * Item 596 do checklist ("Contas de mídia ilegíveis depois de atualizar"), sem TV: um midia.json que a chave DESTE app
 * nunca abre (a tag GCM não confere: veio de outra instalação) vai para o lado na primeira leitura, vira midia.json.ilegivel,
 * e o aviso no log sai UMA vez só, não a cada leitura como na Sala em 03/12/2026.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class MidiaIlegivelTest {
    private val ctx get() = RuntimeEnvironment.getApplication()
    private var instalouChaveiro = false

    @Before fun prepara() {
        // O chaveiro de mentira é global na JVM: quem o instalou o tira no fim (ServiceAccountsUnreadableTest depende de NÃO haver).
        instalouChaveiro = Security.getProvider("AndroidKeyStore") == null
        ChaveiroDeTeste.instalar(); AppContext.app = ctx
        ShadowLog.clear()
    }

    @After fun limpa() { if (instalouChaveiro) Security.removeProvider("AndroidKeyStore") }

    /** Cifra de verdade com a chave do app e estraga o último byte: o GCM recusa (AEADBadTagException), como a chave de outra instalação. */
    private fun arquivoDeOutraChave(): String {
        val (dados, iv) = PlayerArmazem.cifrar("[]")
        val bytes = Base64.decode(dados, Base64.DEFAULT)
        bytes[bytes.size - 1] = (bytes[bytes.size - 1].toInt() xor 0x55).toByte()
        return JSONObject().put("dados", Base64.encodeToString(bytes, Base64.NO_WRAP)).put("iv", iv).toString()
    }

    @Test fun arquivoDeOutraChaveVaiDeLadoNaLeituraEOAvisoSaiUmaVez() {
        val pasta = PlayerArmazem.pasta(ctx)
        val arq = File(pasta, "midia.json")
        val deLado = File(pasta, "midia.json.ilegivel")
        deLado.delete()
        val conteudo = arquivoDeOutraChave()
        arq.writeText(conteudo)

        assertTrue("a leitura devolve vazio, sem erro", MidiaArmazem.contas(ctx).isEmpty())
        assertFalse("o arquivo saiu do lugar", arq.exists())
        assertEquals("e ficou guardado, intacto", conteudo, deLado.readText())

        repeat(3) { assertTrue(MidiaArmazem.contas(ctx).isEmpty()) }
        val logs = ShadowLog.getLogsForTag("TvLauncher.Midia")
        assertEquals("o aviso de ilegível não repete a cada leitura", 1, logs.count { "ilegíveis" in it.msg })
        assertEquals("o aviso de arquivo posto de lado sai uma vez", 1, logs.count { "postas de lado" in it.msg })
    }

    @Test fun contasDeTvEstragadasSaemDoCaminhoNaPrimeiraMudanca() {
        val arq = PlayerArmazem.arquivoContas(ctx)
        val deLado = File(arq.path + ".ilegivel")
        deLado.delete()
        arq.writeText("lixo")
        PlayerArmazem.apagar(ctx, "x")
        assertEquals("lixo", deLado.readText())
        assertEquals("a lista voltou a ser lida", emptyList<Any>(), PlayerArmazem.fontesParaBackup(ctx))
    }
}
