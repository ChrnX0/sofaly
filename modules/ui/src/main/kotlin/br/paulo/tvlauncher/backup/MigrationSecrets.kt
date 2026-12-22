package br.paulo.tvlauncher.backup

import br.paulo.tvlauncher.safeSummary
import android.content.Context
import android.util.Log
import br.paulo.tvlauncher.mcp.TunelTailscale
import br.paulo.tvlauncher.network.CasaHA
import br.paulo.tvlauncher.network.UnifiArmazem
import br.paulo.tvlauncher.optText
import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.player.PlayerDados
import br.paulo.tvlauncher.player.ServicosContas
import org.json.JSONArray
import org.json.JSONObject

// Os segredos da troca de pacote (fase 5 da refatoração G): saíram do BackupCompleto.kt sem mudar nada. Quem cifra com o
// Keystore tem de aparecer em [MigrationSecrets.export] e voltar em [MigrationSecrets.restore] (BackupHandoverTest).
object MigrationSecrets {
    private const val TAG = "TvLauncher.BackupCompleto"

    /**
     * Troca de pacote (19/11/2026, PackageMigration.kt): os mesmos segredos do [BackupCompleto.exportar], em claro, para o app novo
     * trancá-los com o Keystore DELE. Só sai pelo MigrationProvider, que só responde ao app da nossa chave.
     */
    fun export(ctx: Context): JSONObject {
        val app = ctx.applicationContext
        val s = JSONObject().put("iptv", JSONArray(PlayerDados.fontesParaJson(PlayerArmazem.fontes(app))))
        UnifiArmazem.chave(app)?.let { s.put("unifi", it) }
        br.paulo.tvlauncher.network.AdGuardStore.chave(app)?.let { s.put("adguard", it) }
        TunelTailscale.chave(app)?.let { s.put("tailscale", it) }
        CasaHA.tokenParaBackup(app)?.let { s.put("casa_ha", it) }
        ServicosContas.paraBackup(app)?.let { s.put("servicos", it) }
        // Revisor 26/11: sem estes, o backup noturno do app novo não abria a senha, se desligava sozinho e esquecia o Drive.
        BackupNoturno.senhaParaMigracao(app)?.let { s.put("noturno_senha", it) }
        // Só se já existe: não cria identidade no antigo só para migrar.
        if (app.getSharedPreferences("relay", Context.MODE_PRIVATE).contains("chaves"))
            br.paulo.tvlauncher.relay.RelayTv.paraMigracao(app)?.let { s.put("relay", it) }
        DriveBackup.contaParaMigracao(app)?.let { (email, refresh) -> s.put("drive_email", email).put("drive_refresh", refresh) }
        // Também copiados como arquivo/preferência e cifrados pelo Keystore do antigo (r27, 03/12/2026): sem estes o app
        // novo não abria o midia.json (SMB, Plex, Jellyfin, nuvens; nem dava para cadastrar outra), a conta antiga do
        // OpenSubtitles e a chave da IA da Sofy.
        br.paulo.tvlauncher.player.MidiaArmazem.paraMigracao(app)?.let { s.put("media_accounts", it) }
        br.paulo.tvlauncher.player.LegendaBaixar.conta(app)?.let {
            s.put("subtitles_account", JSONObject().put("key", it.chaveApi).put("user", it.usuario).put("password", it.senha))
        }
        val sofy = JSONObject()
        for (slot in listOf("", br.paulo.tvlauncher.observer.SofyAi.BACKUP))
            br.paulo.tvlauncher.observer.SofyAi.keyForMigration(app, slot)?.let { sofy.put(slot.ifEmpty { "main" }, it) }
        if (sofy.length() > 0) s.put("sofy_ai_keys", sofy)
        return s
    }

    /**
     * No app novo, depois da cópia dos arquivos: tranca cada segredo de novo. As versões cifradas que vieram copiadas são
     * do Keystore do antigo e não abrem aqui; cada "definir" grava por cima. Um que falhe não para os outros.
     */
    fun restore(ctx: Context, s: JSONObject) {
        val app = ctx.applicationContext
        fun passo(nome: String, ok: () -> Boolean) {
            val r = runCatching(ok).getOrElse { Log.w(TAG, "migração, $nome: ${it.safeSummary()}"); false }
            if (!r) Log.w(TAG, "migração: $nome não passou")
        }
        passo("iptv") { PlayerArmazem.substituirContas(app, PlayerDados.fontesDeJson(s.optJSONArray("iptv")?.toString())) }
        s.optText("unifi").ifEmpty { null }?.let { passo("unifi") { UnifiArmazem.definirChave(app, it) } }
        s.optText("adguard").ifEmpty { null }?.let { passo("adguard") { br.paulo.tvlauncher.network.AdGuardStore.definirChave(app, it) } }
        s.optText("tailscale").ifEmpty { null }?.let { passo("tailscale") { TunelTailscale.definirChave(app, it) } }
        s.optText("casa_ha").ifEmpty { null }?.let { passo("casa_ha") { CasaHA.definirToken(app, it) } }
        s.optText("servicos").ifEmpty { null }?.let { passo("servicos") { ServicosContas.restaurarDoBackup(app, it) } }
        s.optText("noturno_senha").ifEmpty { null }?.let { passo("backup noturno") { BackupNoturno.definirSenha(app, it) } }
        s.optText("relay").ifEmpty { null }?.let { passo("relay") { br.paulo.tvlauncher.relay.RelayTv.deMigracao(app, it) } }
        val email = s.optText("drive_email"); val refresh = s.optText("drive_refresh")
        if (email.isNotEmpty() && refresh.isNotEmpty()) passo("drive") { DriveBackup.guardarConta(app, email, refresh) }
        s.optText("media_accounts").ifEmpty { null }?.let { passo("media") { br.paulo.tvlauncher.player.MidiaArmazem.deMigracao(app, it) } }
        s.optJSONObject("subtitles_account")?.let { o ->
            passo("subtitles") {
                br.paulo.tvlauncher.player.LegendaBaixar.definirConta(app,
                    br.paulo.tvlauncher.player.LegendaBaixar.Conta(o.optText("key"), o.optText("user"), o.optText("password"))).isSuccess
            }
        }
        s.optJSONObject("sofy_ai_keys")?.let { o ->
            for (slot in listOf("", br.paulo.tvlauncher.observer.SofyAi.BACKUP)) o.optText(slot.ifEmpty { "main" }).ifEmpty { null }?.let { k ->
                passo("sofy_ai $slot") { br.paulo.tvlauncher.observer.SofyAi.restoreKeyFromMigration(app, slot, k) }
            }
        }
    }
}
