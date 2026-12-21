package br.paulo.tvlauncher

import android.content.Context
import br.paulo.tvlauncher.backup.BackupConfig
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class BackupConfigCacaTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()

    private fun backupJson(launcher: JSONObject): JSONObject = JSONObject()
        .put("versao", 2)
        .put("pacote", ctx.packageName)
        .put("arquivos", JSONObject().put("launcher", launcher))

    private fun falhaValidar(launcher: JSONObject): IllegalArgumentException {
        try {
            BackupConfig.validar(ctx, JSONObject(backupJson(launcher).toString()))
            org.junit.Assert.fail("esperava IllegalArgumentException para $launcher")
            throw AssertionError()
        } catch (e: IllegalArgumentException) {
            return e
        }
    }

    @Test fun validarRejeitaNullENaoTextoEmStringEConjunto() {
        falhaValidar(JSONObject().put("tema", JSONObject().put("t", "s").put("v", JSONObject.NULL)))
        falhaValidar(JSONObject().put("tema", JSONObject().put("t", "s").put("v", 123)))
        falhaValidar(JSONObject().put("ocultos", JSONObject().put("t", "ss").put("v", JSONArray().put("ok").put(JSONObject.NULL))))
        falhaValidar(JSONObject().put("ocultos", JSONObject().put("t", "ss").put("v", JSONArray().put(123))))
    }

    @Test fun validarRejeitaFloatInfinitoQueQuebrariaProximoExport() {
        val raw = """{"versao":2,"pacote":"${ctx.packageName}","arquivos":{"launcher":{"escala":{"t":"f","v":1e40}}}}"""
        try {
            BackupConfig.validar(ctx, JSONObject(raw))
            org.junit.Assert.fail("esperava IllegalArgumentException para 1e40")
        } catch (_: IllegalArgumentException) {
        }
    }

    @Test fun importarRejeitaUtf8AcimaDeLimiteBytes() {
        val temaMultibyte = "ã".repeat(300_000)
        val raw = """{"versao":2,"pacote":"${ctx.packageName}","arquivos":{"launcher":{"tema":{"t":"s","v":"$temaMultibyte"}}}}"""
        assertTrue(raw.length <= BackupConfig.LIMITE_BYTES)
        assertTrue(raw.toByteArray(Charsets.UTF_8).size > BackupConfig.LIMITE_BYTES)
        try {
            BackupConfig.importar(ctx, raw)
            org.junit.Assert.fail("esperava IllegalArgumentException para UTF-8 > LIMITE_BYTES")
        } catch (_: IllegalArgumentException) {
        }
    }

    @Test fun importarGravaCopiaAnteriorEAtualizaPrefs() {
        val prefs = ctx.getSharedPreferences("launcher", Context.MODE_PRIVATE)
        prefs.edit().clear().putString("tema", "claro").commit()
        val entrada = backupJson(JSONObject().put("tema", JSONObject().put("t", "s").put("v", "escuro"))).toString()

        val n = BackupConfig.importar(ctx, entrada)

        assertEquals(1, n)
        assertEquals("escuro", prefs.getString("tema", null))
        val anterior = BackupConfig.arquivoAnterior(ctx)
        assertTrue(anterior.exists())
        val prevJson = JSONObject(anterior.readText())
        assertEquals("claro", prevJson.getJSONObject("arquivos").getJSONObject("launcher").getJSONObject("tema").getString("v"))
        assertFalse(File(ctx.filesDir, ".backup-antes-de-restaurar.json.tmp").exists())
    }
}
