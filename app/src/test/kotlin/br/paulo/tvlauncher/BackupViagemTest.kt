package br.paulo.tvlauncher

import android.content.Context
import br.paulo.tvlauncher.backup.BackupCompleto
import br.paulo.tvlauncher.backup.CofreBackup
import br.paulo.tvlauncher.telas.ChaveiroDeTeste
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * A viagem do backup completo, que é o que o "Restaurar do Google Drive" faz depois de baixar a cópia (checklist 381):
 * exportar → trancar com a senha → importar. O Drive em si (conta, rede) NÃO foi usado: o envelope vai e volta na memória.
 * Prova só a lógica: senha errada e arquivo adulterado não mudam NADA; versão ou app errados são recusados antes de
 * mexer; a senha certa traz de volta o que mudou desde a cópia.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class BackupViagemTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    private var instalouChaveiro = false
    private val prefs get() = ctx.getSharedPreferences("launcher", Context.MODE_PRIVATE)
    private val senha = "senha-do-teste-123"

    @Before fun prepara() {
        instalouChaveiro = java.security.Security.getProvider("AndroidKeyStore") == null
        ChaveiroDeTeste.instalar(); AppContext.app = ctx
        prefs.edit().putString("marca_teste", "da cópia").commit()
    }

    @After fun limpa() {
        prefs.edit().remove("marca_teste").commit()
        if (instalouChaveiro) java.security.Security.removeProvider("AndroidKeyStore")
    }

    private fun marca() = prefs.getString("marca_teste", null)

    private fun refaz(mudar: (JSONObject) -> Unit): String {
        val claro = CofreBackup.abrir(BackupCompleto.exportar(ctx, senha), senha)
        return CofreBackup.trancar(JSONObject(claro).also(mudar).toString(), senha)
    }

    @Test fun senhaCertaTrazDeVoltaOQueMudouDepoisDaCopia() {
        val cofre = BackupCompleto.exportar(ctx, senha)
        assertTrue("o envelope é texto cifrado, sem a marca em claro", !cofre.contains("da cópia"))
        prefs.edit().putString("marca_teste", "mudou depois").commit()
        val n = BackupCompleto.importar(ctx, cofre, senha)
        assertTrue(n > 0)
        assertEquals("da cópia", marca())
    }

    @Test fun senhaErradaNaoMudaNada() {
        val cofre = BackupCompleto.exportar(ctx, senha)
        prefs.edit().putString("marca_teste", "mudou depois").commit()
        try { BackupCompleto.importar(ctx, cofre, "outra-senha-qualquer"); fail("devia recusar a senha errada") }
        catch (_: CofreBackup.SenhaErrada) {}
        assertEquals("mudou depois", marca())
    }

    @Test fun arquivoAlteradoNaoMudaNada() {
        val cofre = BackupCompleto.exportar(ctx, senha)
        prefs.edit().putString("marca_teste", "mudou depois").commit()
        val i = cofre.length / 2
        val adulterado = cofre.substring(0, i) + (if (cofre[i] == 'A') 'B' else 'A') + cofre.substring(i + 1)
        try { BackupCompleto.importar(ctx, adulterado, senha); fail("devia recusar o arquivo alterado") }
        catch (_: CofreBackup.SenhaErrada) {} catch (_: IllegalArgumentException) {}
        assertEquals("mudou depois", marca())
    }

    @Test fun versaoOuAppErradosSaoRecusadosAntesDeMexer() {
        prefs.edit().putString("marca_teste", "mudou depois").commit()
        val velha = refaz { it.put("versao", 2) }
        val deOutroApp = refaz { it.put("pacote", "com.outro.app") }
        for (cofre in listOf(velha, deOutroApp)) {
            try { BackupCompleto.importar(ctx, cofre, senha); fail("devia recusar") } catch (_: IllegalArgumentException) {}
        }
        assertEquals("mudou depois", marca())
    }

    @Test fun tipoDeChaveTrocadoNoBackupEhRecusadoSemMexer() {
        val cofre = BackupCompleto.exportar(ctx, senha)
        prefs.edit().putString("marca_teste", "mudou depois").commit()
        val estragado = CofreBackup.trancar(JSONObject(CofreBackup.abrir(cofre, senha)).also {
            it.getJSONObject("preferencias").getJSONObject("launcher").put("marca_teste", JSONObject().put("t", "i").put("v", "texto"))
        }.toString(), senha)
        try { BackupCompleto.importar(ctx, estragado, senha); fail("devia recusar") } catch (_: IllegalArgumentException) {}
        assertEquals("mudou depois", marca())
    }

    @Test fun iptvEstragadoNoBackupEhRecusadoSemApagarContas() {
        val fonte = br.paulo.tvlauncher.player.FonteTv("f1", "Teste", br.paulo.tvlauncher.player.FonteTv.TIPO_M3U, "http://e.invalid/a.m3u")
        assertTrue(br.paulo.tvlauncher.player.PlayerArmazem.substituirContas(ctx, listOf(fonte)))
        try {
            val casos = listOf<Any>(
                JSONObject.NULL,
                "lixo",
                org.json.JSONArray().put(JSONObject().put("ruim", 1)),
            )
            for (v in casos) {
                val cofre = refaz { it.getJSONObject("segredos").put("iptv", v) }
                val falha = runCatching { BackupCompleto.importar(ctx, cofre, senha) }.exceptionOrNull()
                assertTrue("iptv=$v devia dar IllegalArgumentException, veio $falha", falha is IllegalArgumentException)
                assertEquals(listOf("f1"), br.paulo.tvlauncher.player.PlayerArmazem.fontes(ctx).map { it.id })
            }
        } finally {
            br.paulo.tvlauncher.player.PlayerArmazem.substituirContas(ctx, emptyList())
        }
    }

    @Test fun preferenciaComumNaoObjetoEArquivoNumericoLancamIllegalArgument() {
        val prefNaoObj = refaz { it.getJSONObject("preferencias").put("launcher", "lixo") }
        val f1 = runCatching { BackupCompleto.importar(ctx, prefNaoObj, senha) }.exceptionOrNull()
        assertTrue("pref não-objeto devia dar IllegalArgumentException, veio $f1", f1 is IllegalArgumentException)

        val arqNum = refaz { it.getJSONObject("arquivos").put("player/favoritos.json", 1234) }
        val f2 = runCatching { BackupCompleto.importar(ctx, arqNum, senha) }.exceptionOrNull()
        assertTrue("arquivo numérico devia dar IllegalArgumentException, veio $f2", f2 is IllegalArgumentException)
    }
}
