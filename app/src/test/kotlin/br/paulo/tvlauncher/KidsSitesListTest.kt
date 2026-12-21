package br.paulo.tvlauncher

import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.web.BrowserKids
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
 * Caça 03/12/2026: no modo infantil do navegador os pais só conseguiam liberar sites, nunca ver a lista nem tirar um.
 * A lista mora num arquivo do player (lido do disco nos dois processos: o :browser grava ao liberar, as Configurações
 * tiram), e a aba Controle parental tem a linha que mostra e remove, atrás do PIN dos pais.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class KidsSitesListTest {
    private val ctx get() = RuntimeEnvironment.getApplication()
    private fun fonte(nome: String) = CodeSource.file(nome).readText()

    @Test fun listaAntigaDasPrefsContinuaValendoAteAPrimeiraGravacao() {
        File(PlayerArmazem.pasta(ctx), BrowserKids.SITES_FILE).delete()
        ctx.getSharedPreferences("browser_kids", 0).edit().putString("sites", """["youtube.com","g1.globo.com"]""").commit()
        assertEquals(setOf("youtube.com", "g1.globo.com"), PlayerArmazem.kidsSites(ctx))
        assertTrue(PlayerArmazem.setKidsSites(ctx, BrowserKids.remove(PlayerArmazem.kidsSites(ctx), "youtube.com")))
        assertEquals(setOf("g1.globo.com"), PlayerArmazem.kidsSites(ctx))
        // Depois de gravado, o arquivo vale (as prefs velhas não ressuscitam o site tirado).
        assertEquals("""["g1.globo.com"]""", File(PlayerArmazem.pasta(ctx), BrowserKids.SITES_FILE).readText())
        assertTrue(PlayerArmazem.setKidsSites(ctx, emptySet()))
        assertTrue(PlayerArmazem.kidsSites(ctx).isEmpty())
    }

    @Test fun abaParentalMostraERemoveSitesComPin() {
        val f = fonte("ConfigParentalTab.kt")
        val linha = f.indexOf("R.string.browser_kids_sites)")
        assertTrue("a aba parental tem a linha dos sites", linha >= 0)
        val corpo = f.substringAfter("fun ConfigLauncherActivity.kidsSitesList(").substringBefore("\n}")
        assertTrue(corpo.contains("BrowserKids.remove("))
        assertTrue(corpo.contains("PlayerArmazem.setKidsSites("))
        val trecho = f.substring(linha, f.indexOf("kidsSitesList()", linha))
        assertTrue("abrir a lista pede o PIN dos pais", trecho.contains("pedirPinParental"))
    }

    // Revisão: restaurar um backup de antes do arquivo (só as prefs) trazia a lista do backup, não a desta TV.
    @Test fun backupAntigoSoComAsPrefsViraOArquivo() {
        val antigo = org.json.JSONObject().put("browser_kids", org.json.JSONObject()
            .put("sites", org.json.JSONObject().put("t", "s").put("v", """["youtube.com"]""")))
        val conv = br.paulo.tvlauncher.backup.BackupCompleto.kidsSitesFromLegacyPrefs(emptySet(), antigo)
        assertEquals("""["youtube.com"]""", conv?.toString(Charsets.UTF_8))
        // Prefs vazias no backup (nada liberado lá): a lista restaurada é vazia, não a desta TV.
        val vazio = org.json.JSONObject().put("browser_kids", org.json.JSONObject())
        assertEquals("[]", br.paulo.tvlauncher.backup.BackupCompleto.kidsSitesFromLegacyPrefs(emptySet(), vazio)?.toString(Charsets.UTF_8))
        // O backup novo traz o arquivo: ele vale, as prefs velhas não convertem.
        assertEquals(null, br.paulo.tvlauncher.backup.BackupCompleto.kidsSitesFromLegacyPrefs(setOf("player/browser_kids.json"), antigo))
        // Backup de antes do navegador infantil (sem as prefs): a lista desta TV fica.
        assertEquals(null, br.paulo.tvlauncher.backup.BackupCompleto.kidsSitesFromLegacyPrefs(emptySet(), org.json.JSONObject()))
    }

    @Test fun navegadorLeEGravaNoArquivoEAoLiberarParteDoDisco() {
        val f = fonte("BrowserActivity.kt")
        assertFalse("nada de prefs por processo", f.contains("getSharedPreferences(\"browser_kids\""))
        // A liberação com PIN mora em BrowserKidsMode.kt desde a fase 5 da refatoração G.
        assertTrue(fonte("BrowserKidsMode.kt").contains("BrowserKids.add(PlayerArmazem.kidsSites(this), url)"))
        assertTrue("o backup leva a lista", BrowserKids.SITES_FILE in br.paulo.tvlauncher.backup.BackupCompleto.ARQUIVOS_PLAYER)
    }
}
