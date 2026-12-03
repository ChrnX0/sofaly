package br.paulo.tvlauncher.player

import br.paulo.tvlauncher.CodeSource
import br.paulo.tvlauncher.player.ServicosFilmes.Servico
import br.paulo.tvlauncher.player.SincronizarFilmes.ListaFora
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
 * Caça (sync-signout-lists, 03/12/2026): sair do Trakt ou do MDBList dizia "A TV esquece a conta", mas as listas dele
 * escolhidas para o catálogo ficavam em Filmes/Séries para sempre (títulos congelados do disco) e, sem a conta, não havia
 * como tirá-las. Agora o sair tira as listas DESSE serviço e apaga os arquivos delas; as do outro serviço ficam.
 * A limpeza NÃO fica no esquecer: ele também roda quando outro perfil assume a sincronização, e lá as listas da casa ficam.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class SyncSignOutListsTest {
    private val ctx get() = RuntimeEnvironment.getApplication()
    private val trakt = ListaFora("trakt", "55", "Machete order", 5)
    private val mdblist = ListaFora("mdblist", "2194", "Top 250 IMDb", 250)

    private fun arquivo(l: ListaFora) = File(File(PlayerArmazem.pasta(ctx), "listas_fora").apply { mkdirs() }, "${l.servico}_${l.id}.json")

    private fun escolher() {
        ServicosSync.definirListas(ctx, listOf(trakt, mdblist))
        listOf(trakt, mdblist).forEach { arquivo(it).writeText("""{"em":${System.currentTimeMillis()},"itens":[]}""") }
    }

    @Test fun sairDoTraktTiraSoAsListasDoTrakt() {
        escolher()
        ServicosSync.signOut(ctx, Servico.TRAKT)
        assertEquals(listOf(mdblist), ServicosSync.listas(ctx))
        assertFalse("o arquivo da lista do Trakt vai junto", arquivo(trakt).exists())
        assertTrue("a do MDBList fica", arquivo(mdblist).exists())
    }

    @Test fun sairDoMdblistTiraSoAsListasDoMdblist() {
        escolher()
        ServicosSync.signOut(ctx, Servico.MDBLIST)
        assertEquals(listOf(trakt), ServicosSync.listas(ctx))
        assertFalse(arquivo(mdblist).exists())
        assertTrue(arquivo(trakt).exists())
    }

    @Test fun sairDoSimklNaoMexeNasListas() {
        escolher()
        ServicosSync.signOut(ctx, Servico.SIMKL)
        assertEquals(listOf(trakt, mdblist), ServicosSync.listas(ctx))
    }

    /** Troca de dono da sincronização (definirOpcoes/esquecerPerfil chamam o esquecer): as listas da casa ficam. */
    @Test fun esquecerSozinhoNaoTiraAsListas() {
        escolher()
        ServicosSync.esquecer(ctx, Servico.TRAKT)
        assertEquals(listOf(trakt, mdblist), ServicosSync.listas(ctx))
        assertTrue(arquivo(trakt).exists())
    }

    /** As duas portas do "Sair" (tela da conta e painel) usam o mesmo caminho, que leva as listas junto. */
    @Test fun asDuasPortasDoSairUsamOSignOut() {
        for (nome in listOf("SincronizarActivity.kt", "PainelServicos.kt")) {
            val fonte = CodeSource.file(nome).readText()
            assertTrue("$nome chama ServicosSync.signOut", "ServicosSync.signOut(" in fonte)
            assertFalse("$nome não sai pela metade", "ServicosContas.sair(" in fonte)
        }
    }

    /** TVs que já saíram antes do conserto: a lista de um serviço sem conta não vira categoria no catálogo. */
    @Test fun catalogoSoMostraListasDeServicoConectado() {
        val l = listOf(trakt, mdblist)
        assertEquals(listOf(mdblist), SincronizarFilmes.listsWithAccount(l, setOf("mdblist")))
        assertEquals(l, SincronizarFilmes.listsWithAccount(l, setOf("trakt", "mdblist")))
        assertEquals(emptyList<ListaFora>(), SincronizarFilmes.listsWithAccount(l, emptySet()))
    }
}
