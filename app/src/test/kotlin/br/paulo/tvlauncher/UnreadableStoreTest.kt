package br.paulo.tvlauncher

import br.paulo.tvlauncher.alarm.Lembretes
import br.paulo.tvlauncher.player.ContaMidia
import br.paulo.tvlauncher.player.MidiaArmazem
import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.player.ServicosContas
import br.paulo.tvlauncher.player.ServicosFilmes.Servico
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * "Não consegui ler" não é "não tem nada": nada grava por cima do que não leu, e o que está estragado é guardado de lado.
 * Um diretório no lugar do arquivo faz a leitura falhar como um erro de disco faria; sem o provedor AndroidKeyStore a
 * decifragem falha como num soluço do Keystore.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class UnreadableStoreTest {
    private val ctx get() = RuntimeEnvironment.getApplication()
    private val lembrete = Lembretes.Lembrete("c1", "Canal", "Jogo", 4_000_000_000_000, 4_000_000_360_000)

    private fun asides(f: File) = f.parentFile!!.listFiles()!!.filter { it.name.startsWith(f.name + ".unreadable") }

    @Test fun lembretesIlegiveisNaoSaoGravadosPorCima() {
        val f = File(ctx.filesDir, "lembretes.json")
        f.delete(); f.mkdirs()
        assertNull(LembretesTv.listarOuNull(ctx))
        assertNull(LembretesTv.editar(ctx) { it + lembrete })
        assertTrue("o que havia lá continua", f.isDirectory)
        f.deleteRecursively()
        assertEquals("sem arquivo é vazio de verdade", emptyList<Lembretes.Lembrete>(), LembretesTv.listarOuNull(ctx))
    }

    @Test fun lembretesEstragadosFicamGuardadosDeLado() {
        val f = File(ctx.filesDir, "lembretes.json")
        asides(f).forEach { it.delete() }
        f.writeText("[{\"canal\":")   // cortado no meio
        assertNotNull(LembretesTv.editar(ctx) { it + lembrete })
        assertEquals("[{\"canal\":", asides(f).single().readText())
        assertEquals(listOf(lembrete), LembretesTv.listar(ctx))
    }

    @Test fun quemNaoLeuNaoGravaMesmoQueDepoisDeParaLer() {
        val f = File(ctx.filesDir, "store.json")
        f.delete(); f.mkdirs()
        assertNull(StoredFile.read(f))
        f.deleteRecursively(); f.writeText("[\"a\",\"b\"]")
        assertFalse("a leitura de quem vai gravar falhou", StoredFile.mayReplace(f))
        assertNotNull(StoredFile.read(f))
        assertTrue(StoredFile.mayReplace(f))
    }

    @Test fun favoritosEstragadosFicamGuardadosDeLado() {
        val f = File(PlayerArmazem.pasta(ctx), "favoritos.json")
        asides(f).forEach { it.delete() }
        f.writeText("lixo")
        PlayerArmazem.definirFavoritos(ctx, setOf("c1"))
        assertEquals("lixo", asides(f).single().readText())
        assertEquals(setOf("c1"), PlayerArmazem.favoritos(ctx))
    }

    @Test fun listaEmPreferenciasEstragadaFicaGuardada() {
        val p = ctx.getSharedPreferences("store", 0)
        p.edit().putString("lista", "[{").apply()
        StoredFile.keepUnreadable(p, "lista")
        assertEquals("[{", p.getString("lista_unreadable", null))
    }

    @Test fun contasDeMidiaNumSolucoDoKeystoreNaoSomemNemSaoRegravadas() {
        val f = File(PlayerArmazem.pasta(ctx), "midia.json")
        for (conteudo in listOf("""{"dados":"AAAA","iv":"BBBB"}""")) {
            f.writeText(conteudo)
            assertNull("não é lista vazia", MidiaArmazem.contasOuNull(ctx))
            assertNull(MidiaArmazem.salvar(ctx, ContaMidia("", ContaMidia.SMB, "NAS", "nas")))
            assertFalse(MidiaArmazem.apagar(ctx, "x"))
            assertEquals(conteudo, f.readText())
        }
        f.delete()
        assertEquals(emptyList<ContaMidia>(), MidiaArmazem.contasOuNull(ctx))
    }

    @Test fun contasEstragadasVaoParaOLadoEDeixamDeTravar() {
        val f = File(PlayerArmazem.pasta(ctx), "midia.json")
        val aside = File(f.path + ".ilegivel")
        aside.delete()
        for (conteudo in listOf("lixo", "", """{"dados":"AAAA"}""", """{"dados":"a","iv":"BBBB"}""")) {
            f.writeText(conteudo)
            assertEquals(emptyList<ContaMidia>(), MidiaArmazem.contasOuNull(ctx))
            assertFalse("sai do caminho: dá para cadastrar de novo", f.exists())
        }
        assertEquals("a primeira cópia não é apagada pelas seguintes", "lixo", aside.readText())
    }

    @Test fun servicoNumSolucoDoKeystoreApareceComoIlegivel() {
        val f = ServicosContas.arquivo(ctx)
        f.writeText("""{"dados":"AAAA","iv":"BBBB"}""")
        assertEquals(ServicosContas.Situacao.ILEGIVEL, ServicosContas.estado(ctx, Servico.MDBLIST).situacao)
        f.delete()
        assertEquals(ServicosContas.Situacao.DESLIGADO, ServicosContas.estado(ctx, Servico.MDBLIST).situacao)
    }
}
