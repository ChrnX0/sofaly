package br.paulo.tvlauncher

import br.paulo.tvlauncher.player.FonteTv
import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.player.PlayerCarga
import br.paulo.tvlauncher.player.PlayerDados
import br.paulo.tvlauncher.player.ServidorSaude
import br.paulo.tvlauncher.telas.ChaveiroDeTeste
import java.io.File
import java.net.UnknownHostException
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
import br.paulo.tvlauncher.player.contaEfetiva

/**
 * Trocar o endereço do servidor de uma conta (07/12/2026): o id, o nome, o usuário, a senha e a ordem ficam (então
 * favoritos e "Continuar", que são ligados ao id, ficam); e, com a conta principal fora do ar, a outra conta do mesmo
 * usuário serve os filmes e séries. Não verifiquei com um provedor real.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class TrocaEnderecoTest {
    private val ctx get() = RuntimeEnvironment.getApplication()
    private var instalouChaveiro = false

    @Before fun prepara() {
        instalouChaveiro = java.security.Security.getProvider("AndroidKeyStore") == null
        ChaveiroDeTeste.instalar(); AppContext.app = ctx
        File(PlayerArmazem.pasta(ctx), "servidor-saude.json").delete()
    }

    @After fun limpa() {
        PlayerArmazem.fontes(ctx).forEach { PlayerArmazem.apagar(ctx, it.id) }
        File(PlayerArmazem.pasta(ctx), "servidor-saude.json").delete()
        if (instalouChaveiro) java.security.Security.removeProvider("AndroidKeyStore")
    }

    private fun xtream(nome: String, servidor: String, usuario: String = "joao", senha: String = "s3nha", reservas: String = "") =
        PlayerArmazem.adicionar(ctx, nome, FonteTv.TIPO_XTREAM, servidor, usuario, senha, reservas = reservas).getOrThrow()

    @Test fun trocarOEnderecoMantemIdNomeUsuarioSenhaEOrdem() {
        val a = xtream("A", "http://velho.exemplo:8080")
        val b = xtream("B", "http://outro.exemplo:8080", usuario = "maria")
        val r = PlayerArmazem.trocarEndereco(ctx, a.id, "novo.exemplo:8080").getOrThrow()
        assertEquals(a.id, r.id)
        val depois = PlayerArmazem.fontes(ctx)
        assertEquals(listOf(a.id, b.id), depois.map { it.id })   // a ordem
        val nova = depois.first()
        assertEquals("A", nova.nome); assertEquals("joao", nova.usuario); assertEquals("s3nha", nova.senha)
        assertTrue(nova.endereco, nova.endereco.contains("novo.exemplo"))
        assertEquals(b.endereco, depois[1].endereco)
    }

    @Test fun oEnderecoNovoSaiDasReservasEOsOutrosFicam() {
        val a = xtream("A", "http://velho.exemplo:8080", reservas = "http://novo.exemplo:8080, http://res2.exemplo:8080")
        val r = PlayerArmazem.trocarEndereco(ctx, a.id, "http://novo.exemplo:8080").getOrThrow()
        assertTrue(r.endereco.contains("novo.exemplo"))
        assertEquals(1, r.reservas.size)
        assertTrue(r.reservas.single().contains("res2.exemplo"))
    }

    @Test fun enderecoInvalidoIgualOuContaInexistenteNaoMudamNada() {
        val a = xtream("A", "http://velho.exemplo:8080")
        assertTrue(PlayerArmazem.trocarEndereco(ctx, a.id, "").isFailure)
        assertTrue(PlayerArmazem.trocarEndereco(ctx, a.id, "http://velho.exemplo:8080").isFailure)
        assertTrue(PlayerArmazem.trocarEndereco(ctx, "nao-existe", "http://novo.exemplo:8080").isFailure)
        assertEquals(a.endereco, PlayerArmazem.fontes(ctx).single().endereco)
    }

    @Test fun trocarLimpaOAvisoDeServidorForaEEnvelheceAListaGuardadaSemApagar() {
        val a = xtream("A", "http://velho.exemplo:8080")
        repeat(2) { ServidorSaude.falhou(ctx, a.id, UnknownHostException("x"), rede = true) }
        assertEquals(1, ServidorSaude.avisos(ctx).size)
        val filmes = File(PlayerArmazem.pastaCatalogo(ctx), "${a.id}.filmes.json")
        filmes.parentFile?.mkdirs()
        filmes.writeText("[]"); filmes.setLastModified(System.currentTimeMillis())
        PlayerArmazem.trocarEndereco(ctx, a.id, "http://novo.exemplo:8080").getOrThrow()
        assertTrue(ServidorSaude.avisos(ctx).isEmpty())
        assertTrue("a lista guardada continua para mostrar", filmes.exists())
        assertTrue("mas fica velha para baixar de novo", filmes.lastModified() < 10_000L)
    }

    // ------------------------------------------------------------------ a conta que serve

    private fun f(id: String, usuario: String = "joao", senha: String = "s3nha", tipo: String = FonteTv.TIPO_XTREAM) =
        FonteTv(id, id, tipo, "http://$id.exemplo", usuario, senha)

    @Test fun contaEfetivaTrocaSoQuandoAPrincipalCaiEHaOutraDoMesmoUsuario() {
        val velha = f("velha"); val nova = f("nova"); val outro = f("outro", usuario = "maria")
        val todas = listOf(velha, outro, nova)
        assertEquals("sem aviso, a própria conta", velha, PlayerDados.contaEfetiva(velha, todas, emptySet()))
        assertEquals("fora do ar: a outra do mesmo usuário e senha", nova, PlayerDados.contaEfetiva(velha, todas, setOf("velha")))
        assertEquals("a outra também fora: fica a própria", velha, PlayerDados.contaEfetiva(velha, todas, setOf("velha", "nova")))
        assertEquals("usuário diferente não serve", outro, PlayerDados.contaEfetiva(outro, listOf(outro, velha), setOf("outro")))
        assertEquals("senha diferente não serve", velha, PlayerDados.contaEfetiva(velha, listOf(velha, f("x", senha = "outra")), setOf("velha")))
        val m3u = f("lista", tipo = FonteTv.TIPO_M3U)
        assertEquals("lista M3U nunca troca", m3u, PlayerDados.contaEfetiva(m3u, listOf(m3u, nova), setOf("lista")))
    }

    @Test fun contaEfetivaLeOAvisoDoArquivo() {
        val velha = xtream("A", "http://velho.exemplo:8080")
        val nova = xtream("B", "http://novo.exemplo:8080")
        assertEquals(velha.id, PlayerCarga.contaEfetiva(ctx, velha.id)?.id)
        repeat(2) { ServidorSaude.falhou(ctx, velha.id, UnknownHostException("x"), rede = true) }
        assertEquals(nova.id, PlayerCarga.contaEfetiva(ctx, velha.id)?.id)
        ServidorSaude.deuCerto(ctx, velha.id)
        assertFalse(PlayerCarga.contaEfetiva(ctx, velha.id)?.id == nova.id)
    }
}
