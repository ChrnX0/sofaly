package br.paulo.tvlauncher

import android.content.SharedPreferences
import br.paulo.tvlauncher.backup.BackupCompleto
import br.paulo.tvlauncher.backup.BackupConfig
import br.paulo.tvlauncher.family.LocalProfileStore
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

    /** 01/12/2026: o registro dos perfis locais (LocalProfileStore) vai no backup completo e passa pela conferência. */
    @Test fun perfisLocaisSaemNoBackup() {
        assertTrue(LocalProfileStore.PREFS in BackupCompleto.PREFS_EXTRAS)
        assertEquals("local_profiles", LocalProfileStore.PREFS)
        val registro = LocalProfiles.encode(listOf(LocalProfiles.Entry("p-mae-x7k2", 1_000L)))
        val exportado = JSONObject(BackupConfig.exportarArquivo(prefs(mapOf("lista" to registro))).toString())
        val r = BackupCompleto.conferirTipos("local_profiles", exportado, emptyMap<String, Any>()) {}
        assertEquals(listOf(LocalProfiles.Entry("p-mae-x7k2", 1_000L)), LocalProfiles.decode(r.getJSONObject("lista").getString("v")))
    }

    /** As cópias dos perfis vivos entram antes das órfãs: o corte em MAX_COPIAS_PERFIL nunca deixa um vivo de fora. */
    @Test fun copiasDosPerfisVivosPrimeiro() {
        val copias = listOf("favoritos@zeca.json", "posicoes@aaa-velho.json", "favoritos@p-mae-x7k2.json", "posicoes@ana.json")
        assertEquals(listOf("favoritos@p-mae-x7k2.json", "posicoes@ana.json", "favoritos@zeca.json", "posicoes@aaa-velho.json"),
            BackupCompleto.ordenarCopias(copias, setOf("ana", "p-mae-x7k2")))
        assertEquals("sem perfil vivo: ordem alfabética, como antes", copias.sorted(), BackupCompleto.ordenarCopias(copias, emptySet()))
    }

    /** Todos os perfis possíveis (Google + locais) cabem inteiros nas cópias de perfil do backup. */
    @Test fun perfisCabemNoBackup() {
        assertTrue(LocalProfiles.MAX_TOTAL * PerfilDados.ARQUIVOS_POR_PERFIL.size <= BackupCompleto.MAX_COPIAS_PERFIL)
    }

    @Test fun conferirTiposRecusaNuloTipoErradoEFloatInfinito() {
        val invalidos = listOf(
            "s_null" to item("s", JSONObject.NULL),
            "s_num" to item("s", 123),
            "ss_null" to item("ss", org.json.JSONArray().put("ok").put(JSONObject.NULL)),
            "ss_num" to item("ss", org.json.JSONArray().put(123)),
            "f_inf" to item("f", 1e308),
        )
        for ((caso, v) in invalidos) {
            val falha = runCatching { BackupCompleto.conferirTipos("extras", JSONObject().put(caso, v)) {} }.exceptionOrNull()
            assertTrue("devia recusar $caso, mas veio $falha", falha is IllegalArgumentException)
        }
    }

    @Test fun conferirTiposExigeInteiroEmIteracoesDoPin() {
        for (chave in listOf("pin_iteracoes", "fam_iteracoes")) {
            for (v in listOf(item("s", "100000"), item("l", 100_000L))) {
                val falha = runCatching { BackupCompleto.conferirTipos("painel_seguro", JSONObject().put(chave, v)) {} }.exceptionOrNull()
                assertTrue("$chave/$v devia falhar, veio $falha", falha is IllegalArgumentException)
            }
            val ok = BackupCompleto.conferirTipos("painel_seguro", JSONObject().put(chave, item("i", 100_000))) {}
            assertEquals(100_000, ok.getJSONObject(chave).getInt("v"))
        }
    }

    @Test fun conferirTamanhoContaBytesUtf8() {
        val texto = "é".repeat(BackupCompleto.LIMITE_BYTES / 2 + 10)
        assertTrue(texto.length <= BackupCompleto.LIMITE_BYTES)
        assertTrue(texto.toByteArray(Charsets.UTF_8).size > BackupCompleto.LIMITE_BYTES)
        val falha = runCatching { BackupCompleto.conferirTamanho(texto) }.exceptionOrNull()
        assertTrue("devia recusar excesso de bytes UTF-8, veio $falha", falha is IllegalStateException)
    }
}
