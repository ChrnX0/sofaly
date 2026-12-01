package br.paulo.tvlauncher

import android.content.SharedPreferences
import br.paulo.tvlauncher.backup.BackupCompleto
import br.paulo.tvlauncher.backup.BackupConfig
import br.paulo.tvlauncher.family.LocalProfiles
import br.paulo.tvlauncher.family.PerfilDados
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Revisão de lógica (24/11/2026): uma chave que mudou de tipo entre versões (Int virou Long) não pode voltar de um
 * backup antigo com o tipo velho: derrubaria quem a lê. Ela fica de fora; as outras passam.
 */
class BackupCompletoTiposTest {
    private fun item(t: String, v: Any) = JSONObject().put("t", t).put("v", v)

    @Test fun chaveQueMudouDeTipoFicaDeFora() {
        val p = JSONObject().put("volume", item("i", 5)).put("nome", item("s", "Sala"))
        val r = BackupCompleto.conferirTipos("extras", p, mapOf("volume" to 5L, "nome" to "Quarto")) {}
        assertFalse(r.has("volume"))
        assertTrue(r.has("nome"))
    }

    @Test fun chaveNovaOuDoMesmoTipoPassa() {
        val p = JSONObject().put("volume", item("l", 5L)).put("nova", item("b", true))
        val r = BackupCompleto.conferirTipos("extras", p, mapOf("volume" to 7L)) {}
        assertTrue(r.has("volume") && r.has("nova"))
    }

    /**
     * Preferências de mentira só com o `getAll` (o único que o exportar usa). Por quê: testar exportar + conferir sem
     * Robolectric. Como: um Proxy da interface; qualquer outro método falha alto, para o teste não passar por engano.
     */
    private fun prefs(valores: Map<String, Any>): SharedPreferences =
        java.lang.reflect.Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SharedPreferences::class.java)) { _, m, _ ->
            if (m.name == "getAll") valores else throw UnsupportedOperationException(m.name)
        } as SharedPreferences

    /**
     * 01/12/2026: "perfil_nomes" (nome de cada perfil + marca booleana "manual|<conta>") sai no backup completo e passa
     * pela conferência de tipos do importar. Só a metade da exportação: gravar de volta (BackupConfig.aplicar) não roda aqui.
     */
    @Test fun nomesDosPerfisSaemEPassamNaConferencia() {
        assertTrue("perfil_nomes" in BackupCompleto.PREFS_EXTRAS)
        val naTv = mapOf("ana@gmail.com" to "Ana", "manual|ana@gmail.com" to true, "p-mae-x7k2" to "Mãe")
        val exportado = JSONObject(BackupConfig.exportarArquivo(prefs(naTv)).toString())   // ida e volta pelo texto
        val r = BackupCompleto.conferirTipos("perfil_nomes", exportado, mapOf("ana@gmail.com" to "Outro")) {}
        assertEquals(setOf("ana@gmail.com", "manual|ana@gmail.com", "p-mae-x7k2"), r.keys().asSequence().toSet())
        assertEquals("Ana", r.getJSONObject("ana@gmail.com").getString("v"))
        assertEquals(true, r.getJSONObject("manual|ana@gmail.com").getBoolean("v"))
        assertEquals("Mãe", r.getJSONObject("p-mae-x7k2").getString("v"))
    }

    /** Todos os perfis possíveis (Google + locais) cabem inteiros nas cópias de perfil do backup. */
    @Test fun perfisCabemNoBackup() {
        assertTrue(LocalProfiles.MAX_TOTAL * PerfilDados.ARQUIVOS_POR_PERFIL.size <= BackupCompleto.MAX_COPIAS_PERFIL)
    }
}
