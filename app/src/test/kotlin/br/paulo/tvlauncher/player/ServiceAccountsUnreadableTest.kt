package br.paulo.tvlauncher.player

import br.paulo.tvlauncher.player.ServicosFilmes.Servico
import java.io.File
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
 * Caça r27 (media-6): com o servicos.json ilegível (soluço do Keystore), entrar, renovar ou sair de UM serviço gravava
 * só aquela conta (ou apagava o arquivo) e levava junto todas as outras. Agora não grava nada.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class ServiceAccountsUnreadableTest {
    private val ctx get() = RuntimeEnvironment.getApplication()

    @Test fun arquivoIlegivelNaoEhSobrescritoNemApagado() {
        val arq = File(PlayerArmazem.pasta(ctx), "servicos.json")
        val ilegivel = """{"dados":"AAAA","iv":"BBBB"}"""   // não decifra: como o Keystore fora do ar
        arq.writeText(ilegivel)
        assertTrue("a leitura para mostrar segue vazia, sem erro", ServicosContas.contas(ctx).isEmpty())
        assertFalse(ServicosContas.definir(ctx, Servico.MDBLIST, ServicosFilmes.Conta("chave", usuario = "ana")))
        assertEquals(ilegivel, arq.readText())
        assertFalse(ServicosContas.definir(ctx, Servico.TRAKT, null))
        assertTrue("sair de um serviço não apaga o arquivo dos outros", arq.exists())
        assertEquals(ilegivel, arq.readText())
    }

    /** Arquivo estragado (nem JSON) nunca vai abrir: vai para servicos.json.ilegivel em vez de travar o login para sempre. */
    @Test fun arquivoEstragadoVaiDeLado() {
        val arq = File(PlayerArmazem.pasta(ctx), "servicos.json")
        val deLado = File(arq.parentFile, "servicos.json.ilegivel")
        deLado.delete()
        arq.writeText("lixo")
        ServicosContas.definir(ctx, Servico.MDBLIST, ServicosFilmes.Conta("chave", usuario = "ana"))
        assertEquals("lixo", deLado.readText())
        assertTrue(ServicosContas.nuncaVaiAbrir(javax.crypto.AEADBadTagException()))
        assertFalse("soluço do Keystore não põe de lado", ServicosContas.nuncaVaiAbrir(java.security.InvalidKeyException()))
    }
}
