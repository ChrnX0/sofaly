package br.paulo.tvlauncher.telas

import android.accounts.Account
import android.accounts.AccountManager
import android.app.Application
import android.content.Context
import br.paulo.tvlauncher.AppContext
import br.paulo.tvlauncher.Prefs
import br.paulo.tvlauncher.family.LocalProfileCleanup
import br.paulo.tvlauncher.family.LocalProfileStore
import br.paulo.tvlauncher.family.LocalProfiles
import br.paulo.tvlauncher.family.ModoVisita
import br.paulo.tvlauncher.family.Perfil
import br.paulo.tvlauncher.player.PlayerArmazem
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * Perfis locais, pessoas sem conta Google (plano de 01/12/2026, PR 3): a lista unida [Perfil.perfis] e o perfil ativo
 * com o registro de verdade ([LocalProfileStore], SharedPreferences e files/ do Robolectric). Sem o LauncherApp
 * (application = Application): aqui só importa o Perfil, não a partida do app.
 *
 * Fica em telas/ de propósito: é Robolectric (baixa o Android, ~150 MB) e o app/build.gradle.kts só roda telas/ com
 * -Ptelas (workflow telas.yml, com cache); assim o testReleaseUnitTest do "Build e Release" não depende desse download.
 * As partes puras (nomes, ordem das cópias do backup) seguem no teste de sempre (PerfilNomeTest, BackupCompletoTiposTest).
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], application = Application::class)
class PerfilLocalTest {
    private lateinit var app: Application

    @Before fun preparar() {
        app = RuntimeEnvironment.getApplication()
        AppContext.app = app
    }

    private fun contaGoogle(email: String) = shadowOf(AccountManager.get(app)).addAccount(Account(email, "com.google"))

    @Test fun ativaMantemOPerfilLocal() {
        contaGoogle("ana@gmail.com")
        val id = LocalProfileStore.add(app, "Teste")!!
        assertTrue(LocalProfiles.isLocal(id))
        assertEquals(listOf("ana@gmail.com", id), Perfil.perfis(app))   // Google primeiro
        Perfil.definirAtiva(app, id)
        // A HOME chama ativa() a cada volta: o perfil local continua (antes caía na primeira conta Google).
        repeat(3) { assertEquals(id, Perfil.ativa(app)) }
        assertEquals("os favoritos são os do perfil local", id, Perfil.chaveDados(app))
    }

    @Test fun semGoogleOUnicoLocalEOAtivo() {
        val id = LocalProfileStore.add(app, "Ana")!!
        assertEquals(listOf(id), Perfil.perfis(app))
        assertEquals(id, Perfil.ativa(app))
    }

    @Test fun modoVisitaUsaAChaveCompartilhada() {
        val id = LocalProfileStore.add(app, "Bia")!!
        Perfil.definirAtiva(app, id)
        assertEquals(id, Perfil.chaveDados(app))
        ModoVisita.definir(app, true)
        assertEquals("", Perfil.chaveDados(app))
        assertEquals("o perfil escolhido não muda, só os dados", id, Perfil.ativa(app))
    }

    /** A armadilha: passar só as contas Google para ativa() derruba o perfil local. Por isso os chamadores usam perfis(). */
    @Test fun ativaComSoAsContasGoogleCaiNoGoogle() {
        contaGoogle("ana@gmail.com")
        val id = LocalProfileStore.add(app, "Teste")!!
        Perfil.definirAtiva(app, id)
        assertEquals("ana@gmail.com", Perfil.ativa(app, Perfil.contas(app)))
        assertEquals(id, Perfil.ativa(app, Perfil.perfis(app)))
    }

    @Test fun nomeDoRegistroEReserva() {
        val id = LocalProfileStore.add(app, "Mãe")!!
        assertTrue(id.startsWith("p-mae-"))
        assertEquals("Mãe", Perfil.nome(app, id))
        Perfil.definirNome(app, id, null)
        assertEquals("sem nome guardado: \"Person\", nunca o id", app.getString(br.paulo.tvlauncher.resources.R.string.pp_pessoa), Perfil.nome(app, id))
        assertEquals("ana", Perfil.nome(app, "ana@gmail.com"))   // conta Google sem nome: o usuário do e-mail, como antes
    }

    @Test fun limiteDeLocais() {
        val ids = (1..LocalProfiles.MAX).map { LocalProfileStore.add(app, "Pessoa $it") }
        assertTrue(ids.all { it != null })
        assertNull(LocalProfileStore.add(app, "Mais uma"))
        assertEquals(LocalProfiles.MAX, LocalProfileStore.list(app).size)
    }

    // ---------------------------------------------------------------- apagar pela TV (PR 6)

    /** Espera o [Fundo] do apagar terminar (até 5 s). */
    private fun esperar(pronto: () -> Boolean) {
        val ate = System.currentTimeMillis() + 5_000
        while (!pronto() && System.currentTimeMillis() < ate) Thread.sleep(50)
    }

    @Test fun apagarTiraOPerfilESeusDadosENuncaOCompartilhado() {
        contaGoogle("ana@gmail.com")
        val id = LocalProfileStore.add(app, "Vó")!!
        Perfil.definirAtiva(app, id)
        val pasta = PlayerArmazem.pasta(app)
        File(pasta, "favoritos.json").writeText("[1]")
        File(pasta, "favoritos@$id.json").writeText("[2]")
        val launcher = app.getSharedPreferences(Prefs.LAUNCHER, Context.MODE_PRIVATE)
        launcher.edit().putString("ordem", "a").putString("ordem@$id", "b").commit()

        assertTrue(LocalProfileCleanup.run(app, id))
        // na hora: sai da lista e o ativo passa para quem sobrou
        assertEquals(listOf("ana@gmail.com"), Perfil.perfis(app))
        assertEquals("ana@gmail.com", Perfil.ativa(app))
        esperar { Perfil.nomeGuardado(app, id) == null && !launcher.contains("ordem@$id") && !File(pasta, "favoritos@$id.json").exists() }
        assertFalse(File(pasta, "favoritos@$id.json").exists())
        assertFalse(launcher.contains("ordem@$id"))
        assertNull(Perfil.nomeGuardado(app, id))
        // a cópia compartilhada fica intacta
        assertEquals("[1]", File(pasta, "favoritos.json").readText())
        assertEquals("a", launcher.getString("ordem", null))
        // apagar de novo, ou apagar uma conta Google: nada
        assertFalse(LocalProfileCleanup.run(app, id))
        assertFalse(LocalProfileCleanup.run(app, "ana@gmail.com"))
        assertEquals(listOf("ana@gmail.com"), Perfil.perfis(app))
    }

    @Test fun apagarOUnicoPerfilEsvaziaOAtivo() {
        val id = LocalProfileStore.add(app, "Ana")!!
        Perfil.definirAtiva(app, id)
        assertEquals(id, Perfil.chaveDados(app))
        assertTrue(LocalProfileCleanup.run(app, id))
        assertTrue(Perfil.perfis(app).isEmpty())
        assertNull(Perfil.ativa(app))
        assertEquals("os dados voltam ao compartilhado", "", Perfil.chaveDados(app))
    }

    @Test fun removerDoRegistro() {
        val a = LocalProfileStore.add(app, "A")!!
        val b = LocalProfileStore.add(app, "B")!!
        assertTrue(LocalProfileStore.remove(app, a))
        assertEquals(listOf(b), LocalProfileStore.list(app))
        assertFalse(LocalProfileStore.remove(app, a))
        assertTrue(LocalProfileStore.remove(app, b))
        assertTrue(LocalProfileStore.list(app).isEmpty())
    }
}
