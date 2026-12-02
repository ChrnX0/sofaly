package br.paulo.tvlauncher

import br.paulo.tvlauncher.home.AppFolders
import br.paulo.tvlauncher.home.AppFolders.Folder
import org.junit.Assert.assertEquals
import org.junit.Test

/** Pastas de apps guardadas (caça 02/12/2026): um item estragado não apaga as outras pastas. */
class AppFoldersReadTest {
    @Test fun idaEVolta() {
        val l = listOf(Folder("f1", "Filmes", listOf("a.b", "c.d"), "a.b"), Folder("f2", "Jogos"))
        assertEquals(l, AppFolders.Rules.read(AppFolders.Rules.write(l)))
    }

    @Test fun itemEstragadoNaoApagaAsOutras() {
        val boa = Folder("f1", "Filmes", listOf("a.b"))
        val t = AppFolders.Rules.write(listOf(boa)).removeSuffix("]") + ",\"lixo\",{\"id\":\"f2\"}]"
        br.paulo.tvlauncher.observer.StoreSkips.drain()
        assertEquals(listOf(boa), AppFolders.Rules.read(t))
        assertEquals("a Sofy fica sabendo", mapOf("app_folders" to 2), br.paulo.tvlauncher.observer.StoreSkips.drain())
    }
}
