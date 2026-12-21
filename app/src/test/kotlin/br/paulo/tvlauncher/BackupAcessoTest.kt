package br.paulo.tvlauncher

import br.paulo.tvlauncher.backup.BackupCompleto
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Revisor 26/11: restaurar não reabre acesso revogado nem apaga o PIN de hoje; numa TV zerada, o do backup entra. */
class BackupAcessoTest {
    private fun s(v: String) = JSONObject().put("t", "s").put("v", v)
    private val chaves = BackupCompleto.ACESSO_DA_TV.getValue("painel_seguro")

    @Test fun pinDeHojeVenceODoBackup() {
        val backup = JSONObject().put("pin_resumo", s("velho")).put("chaves_acesso", s("revogada")).put("ligado", JSONObject().put("t", "b").put("v", true))
        val hoje = JSONObject().put("pin_resumo", s("novo"))
        BackupCompleto.mesclarAcesso(backup, hoje, chaves)
        assertEquals("novo", backup.getJSONObject("pin_resumo").getString("v"))
        assertFalse(backup.has("chaves_acesso"))   // revogada hoje: não volta
        assertTrue(backup.has("ligado"))           // o resto do backup segue
    }

    @Test fun backupSemPinNaoApagaOPinDeHoje() {
        val backup = JSONObject()
        BackupCompleto.mesclarAcesso(backup, JSONObject().put("pin_resumo", s("atual")), chaves)
        assertEquals("atual", backup.getJSONObject("pin_resumo").getString("v"))
    }

    @Test fun tvZeradaAdotaODoBackup() {
        val backup = JSONObject().put("pin_resumo", s("do backup"))
        BackupCompleto.mesclarAcesso(backup, JSONObject(), chaves)
        assertEquals("do backup", backup.getJSONObject("pin_resumo").getString("v"))
    }

    private fun n(v: Int) = JSONObject().put("t", "i").put("v", v)

    @Test fun consentimentoDeAjudarOutrasCasasNaoViajaNoBackup() {
        val k = BackupCompleto.CONSENTIMENTOS_DA_TV.toList()
        assertEquals(setOf("sofy_community_share", "sofy_fleet_consent", "sentry_report", "vault_cloud", "reminders_push", "reminders_push_estado"), BackupCompleto.CONSENTIMENTOS_DA_TV)
        val backup = JSONObject().put(k[0], n(2)).put(k[1], n(2)).put(k[2], n(2)).put(k[3], n(2)).put(k[4], n(2)).put(k[5], n(2)).put("outra", n(1))
        BackupCompleto.manterConsentimentosDaTv(backup, JSONObject())   // TV zerada: fica desligado
        assertFalse(backup.has(k[0])); assertFalse(backup.has(k[1])); assertFalse(backup.has(k[2])); assertFalse(backup.has(k[3])); assertFalse(backup.has(k[4])); assertFalse(backup.has(k[5]))
        assertTrue(backup.has("outra"))
    }

    @Test fun naMesmaTvOConsentimentoDeHojeFica() {
        val k = BackupCompleto.CONSENTIMENTOS_DA_TV.toList()
        val backup = JSONObject().put(k[0], n(2))
        BackupCompleto.manterConsentimentosDaTv(backup, JSONObject().put(k[1], n(2)))
        assertFalse(backup.has(k[0]))   // o do backup não entra
        assertEquals(2, backup.getJSONObject(k[1]).getInt("v"))   // o de hoje fica
    }
}
