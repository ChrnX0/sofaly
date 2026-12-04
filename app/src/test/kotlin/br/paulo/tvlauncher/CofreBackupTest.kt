package br.paulo.tvlauncher

import br.paulo.tvlauncher.backup.CofreBackup
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CofreBackupTest {
    private val texto = """{"versao":3,"segredos":{"unifi":"abc"},"acento":"ção"}"""

    @Test fun abreComASenhaCerta() {
        val cofre = CofreBackup.trancar(texto, "senha-boa-123")
        assertFalse(cofre.contains("unifi"))          // nada em claro no arquivo
        assertEquals(texto, CofreBackup.abrir(cofre, "senha-boa-123"))
    }

    @Test(expected = CofreBackup.SenhaErrada::class) fun recusaSenhaErrada() {
        CofreBackup.abrir(CofreBackup.trancar(texto, "senha-boa-123"), "senha-ruim-123")
    }

    @Test(expected = CofreBackup.SenhaErrada::class) fun percebeArquivoAlterado() {
        val o = JSONObject(CofreBackup.trancar(texto, "senha-boa-123"))
        val d = o.getString("dados")
        o.put("dados", (if (d[0] == 'A') "B" else "A") + d.substring(1))
        CofreBackup.abrir(o.toString(), "senha-boa-123")
    }

    @Test(expected = IllegalArgumentException::class) fun recusaVoltasForaDoNormal() {
        CofreBackup.abrir(JSONObject(CofreBackup.trancar(texto, "senha-boa-123")).put("voltas", 2_000_000_000).toString(), "senha-boa-123")
    }

    @Test fun backupNovoGuardaAsVoltasDeHojeEOAntigoDe150milAindaAbre() {
        assertEquals(CofreBackup.VOLTAS, JSONObject(CofreBackup.trancar(texto, "senha-boa-123")).getInt("voltas"))
        // Um cofre da versão 1 feito com 150 mil voltas (como os de antes), montado aqui à mão.
        val b64 = java.util.Base64.getEncoder()
        val sal = ByteArray(16) { it.toByte() }; val iv = ByteArray(12) { (it + 1).toByte() }
        val chave = javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(javax.crypto.spec.PBEKeySpec("senha-boa-123".toCharArray(), sal, 150_000, 256)).encoded
        val c = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        c.init(javax.crypto.Cipher.ENCRYPT_MODE, javax.crypto.spec.SecretKeySpec(chave, "AES"), javax.crypto.spec.GCMParameterSpec(128, iv))
        val antigo = JSONObject().put("tipo", CofreBackup.TIPO).put("versao", 1).put("voltas", 150_000)
            .put("sal", b64.encodeToString(sal)).put("iv", b64.encodeToString(iv))
            .put("dados", b64.encodeToString(c.doFinal(texto.toByteArray(Charsets.UTF_8)))).toString()
        assertEquals(texto, CofreBackup.abrir(antigo, "senha-boa-123"))
    }

    @Test fun cadaBackupTemSalNovo() {
        assertNotEquals(CofreBackup.trancar(texto, "senha-boa-123"), CofreBackup.trancar(texto, "senha-boa-123"))
        assertFalse(CofreBackup.senhaValida("curta"))
        // 04/12/2026: senha NOVA pede 12; a de antes (8 a 11) ainda abre e ainda tranca (cópia da noite já configurada).
        assertFalse(CofreBackup.senhaNovaValida("onzechars11"))
        assertTrue(CofreBackup.senhaNovaValida("doze-chars-1"))
        assertFalse(CofreBackup.senhaNovaValida("x".repeat(129)))
        assertTrue(CofreBackup.senhaNovaValida("x".repeat(128)))
        assertTrue(CofreBackup.senhaValida("oitochar"))
    }
}
