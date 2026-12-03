package br.paulo.tvlauncher

import br.paulo.tvlauncher.backup.BackupCompleto
import br.paulo.tvlauncher.player.MidiaArmazem
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Rodada 27 da caça (03/12/2026): o que o backup completo e a troca de pacote levam de uma instalação para outra.
 * backup-1: todo segredo cifrado pelo Keystore precisa passar em claro na troca de pacote (senão o app novo não o abre).
 * backup-2/4/5/9: retrato do desfazer, segredo que não abriu, identidade da TV e o aviso do desfazer incompleto.
 */
class BackupHandoverTest {
    private fun s(v: String) = JSONObject().put("t", "s").put("v", v)

    private fun corpo(texto: String, de: String, ate: String): String {
        val i = texto.indexOf(de); val j = texto.indexOf(ate, i + 1)
        assertTrue("não achei $de", i >= 0 && j > i)
        return texto.substring(i, j)
    }

    /** backup-1: quem cifra com o Keystore (direto ou pelo PlayerArmazem.cifrar) tem de aparecer no que a migração exporta. */
    @Test fun todoSegredoDoKeystorePassaNaTrocaDePacote() {
        val completo = CodeSource.file("BackupCompleto.kt").readText()
        val migracao = CodeSource.file("PackageMigration.kt").readText()
        val exporta = corpo(completo, "fun migrationSecrets", "fun applyMigrationSecrets") + corpo(migracao, "fun exportSecrets", "fun importFromLegacy")
        val donos = CodeSource.all().filter { it.name != "KeystoreAes.kt" }
            .map { it.readText() }
            .filter { "KeystoreAes.cifrar(" in it || "PlayerArmazem.cifrar(" in it }
            .mapNotNull { Regex("""^object (\w+)""", RegexOption.MULTILINE).find(it)?.groupValues?.get(1) }
            .toSet()
        assertTrue("achei os donos de segredo", "MidiaArmazem" in donos && "SofyAi" in donos && "LegendaBaixar" in donos)
        val faltam = donos.filter { "$it." !in exporta }
        assertEquals("segredos do Keystore que a troca de pacote não leva em claro", emptyList<String>(), faltam)
        val aplica = corpo(completo, "fun applyMigrationSecrets", "fun motivoNaTela")
        for (passo in listOf("MidiaArmazem.deMigracao", "LegendaBaixar.definirConta", "SofyAi.restoreKeyFromMigration"))
            assertTrue("o app novo não tranca de novo: $passo", passo in aplica)
    }

    /** backup-1, rede de segurança: só a tag GCM que não confere (outra instalação) põe o midia.json de lado. */
    @Test fun soChaveDeOutraInstalacaoPoeOArquivoDeLado() {
        assertTrue(MidiaArmazem.chaveDeOutraInstalacao(javax.crypto.AEADBadTagException("tag")))
        assertFalse(MidiaArmazem.chaveDeOutraInstalacao(java.security.KeyStoreException("soluço")))
        assertFalse(MidiaArmazem.chaveDeOutraInstalacao(java.security.ProviderException("soluço")))
        assertFalse(MidiaArmazem.chaveDeOutraInstalacao(org.json.JSONException("estragado")))
    }

    /** backup-2: o retrato do desfazer inclui o servicos.json, que o restaurar regrava. */
    @Test fun retratoDoDesfazerTemAsContasDosServicos() {
        val importar = corpo(CodeSource.file("BackupCompleto.kt").readText(), "val arquivosAntes", "val pastaTunel")
        assertTrue("servicos.json fora do retrato do desfazer", "ServicosContas.arquivo(app)" in importar)
    }

    /** backup-4: um segredo que não abriu mantém as chaves cifradas de hoje; os outros seguem o backup. */
    @Test fun segredoIlegivelMantemAChaveDeHoje() {
        val extras = JSONObject()
            .put("unifi_seguro", JSONObject().put("host", s("192.0.2.1")))
            .put("casa_ha", JSONObject().put("endereco", s("ha.lan")))
        val hoje = mapOf(
            "unifi_seguro" to JSONObject().put("chave_cifrada", s("cif")).put("chave_iv", s("iv")).put("host", s("velho")),
            "casa_ha" to JSONObject().put("token_cifrado", s("tok")).put("token_iv", s("iv2")))
        BackupCompleto.manterChavesIlegiveis(extras, setOf("unifi", "adguard"), { hoje[it] ?: JSONObject() })
        val unifi = extras.getJSONObject("unifi_seguro")
        assertEquals("cif", unifi.getJSONObject("chave_cifrada").getString("v"))
        assertEquals("192.0.2.1", unifi.getJSONObject("host").getString("v"))   // o resto vem do backup
        assertFalse("casa_ha não estava ilegível", extras.getJSONObject("casa_ha").has("token_cifrado"))
        assertFalse("o backup não mexe no adguard: nada é criado", extras.has("adguard_seguro"))
    }

    /** backup-4: sem "iptv" no backup (não abriu), restaurar não apaga as contas de TV ao vivo. */
    @Test fun backupSemContasNaoApagaAsDaTv() {
        val t = CodeSource.file("BackupCompleto.kt").readText()
        assertTrue("iptv != null && !PlayerArmazem.substituirContas" in t)
        assertTrue("\"unreadable\"" in corpo(t, "fun exportar(", "fun conferirTamanho"))
    }

    /** backup-5: o envio para a TV nova deixa de fora o aparelho no AdGuard (o crachá do Tailscale também fica). */
    @Test fun identidadeDaTvNaoVaiParaOutra() {
        val prefs = JSONObject().put("adguard_seguro", JSONObject()
            .put("servidor", s("srv")).put("aparelho", s("dev")).put("host", s("abc.d.adguard-dns.com"))
            .put("assinatura", s("x")).put("chave_final", s("1234")))
            .put("launcher", JSONObject().put("host", s("fica")))
        BackupCompleto.tirarIdentidadeDaTv(prefs)
        val ag = prefs.getJSONObject("adguard_seguro")
        assertFalse(ag.has("aparelho") || ag.has("host") || ag.has("assinatura"))
        assertTrue(ag.has("servidor") && ag.has("chave_final"))
        assertTrue("só o adguard_seguro e o tunel_seguro perdem chaves", prefs.getJSONObject("launcher").has("host"))
        // O nome no Tailscale é desta TV: a TV nova escolhe o dela (sofaly-<nome>), senão as duas brigam pelo mesmo nome.
        val tunel = JSONObject().put("tunel_seguro", JSONObject().put("nome", s("onetv-sala.tail1.ts.net"))
            .put("prefixo", s("onetv")).put("hostname", s("onetv-sala")).put("rede", JSONObject().put("t", "b").put("v", true)))
        BackupCompleto.tirarIdentidadeDaTv(tunel)
        val ts = tunel.getJSONObject("tunel_seguro")
        assertFalse(ts.has("nome") || ts.has("prefixo") || ts.has("hostname"))
        assertTrue("as opções do túnel viajam", ts.has("rede"))
        val mudar = CodeSource.file("MudarDeTv.kt").readText()
        assertTrue("MudarDeTv exporta como outra TV", "BackupCompleto.exportar(app, senha, outraTv = true)" in mudar)
        assertTrue("o crachá do Tailscale fica de fora para outra TV",
            "if (!outraTv) lerPequeno(File(TunelTailscale.pastaEstado(app), ESTADO_TUNEL))" in CodeSource.file("BackupCompleto.kt").readText())
    }

    /** backup-9: no restaurar completo o painel não manda baixar a "cópia de antes", que só tem o básico (arquivo, Drive e cópia noturna da TV). */
    @Test fun restaurarCompletoNaoPrometeACopiaDeAntes() {
        val t = CodeSource.file("PanelBackup.kt").readText()
        assertEquals(3, Regex("""completo = true\) \{ BackupCompleto\.importar""").findAll(t).count())
    }
}
