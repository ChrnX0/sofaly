package br.paulo.tvlauncher.observer

import br.paulo.tvlauncher.logFailure
import br.paulo.tvlauncher.TvScreens
import br.paulo.tvlauncher.Http
import br.paulo.tvlauncher.HttpDate
import br.paulo.tvlauncher.TvShell
import br.paulo.tvlauncher.TvNotice
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.util.Log
import br.paulo.tvlauncher.backup.BackupNoturno
import br.paulo.tvlauncher.CaixaTv
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.privilege.SaudeAcesso

/**
 * A parte Android do catálogo de falhas (elevação 2.3; regras em Falhas.kt): junta os sinais da TV, dá os textos no
 * idioma dela e faz o conserto do botão. Mostrada no placar ("Como esta TV está indo", seção "Precisa de atenção"),
 * no player (canal que não volta) e pelo `EXTRAS --es o falhas`.
 */
object FalhasTv {
    private const val TAG = "TvLauncher.Falhas"

    /** Lê os sinais. [comRede] = pergunta a hora à internet (até ~5 s): fora da thread da tela. */
    fun sinais(ctx: Context, comRede: Boolean): Falhas.Sinais {
        val app = ctx.applicationContext
        val agora = System.currentTimeMillis()
        val (hora, certErrado) = if (comRede) horaDaInternet() else null to false
        val vencidas = runCatching { PlayerArmazem.vencimentos(app).count { it.second * 1000 < agora } }.logFailure("TvLauncher.Falhas", "vencimentos").getOrDefault(0)
        return Falhas.Sinais(
            agora = agora,
            livreMb = runCatching { app.filesDir.usableSpace / 1_048_576 }.logFailure("TvLauncher.Falhas", "espaco").getOrNull(),
            horaDaInternet = hora, certificadoForaDaData = certErrado,
            listasVencidas = vencidas,
            // Shell e túnel pelo vigia do acesso, um runCatching por campo: um sinal que falha não apaga os outros.
            shellOk = runCatching { if (SaudeAcesso.shellEsperado(app)) SaudeAcesso.shellOk() else null }.logFailure("TvLauncher.Falhas", "shell").getOrNull(),
            tunelFaltaLogin = runCatching { SaudeAcesso.tunelFaltaLogin(app) }.logFailure("TvLauncher.Falhas", "tunel").getOrDefault(false),
            backupLigado = runCatching { BackupNoturno.ligado(app) }.logFailure("TvLauncher.Falhas", "backupLigado").getOrDefault(false),
            ultimoBackupOk = runCatching { BackupNoturno.ultimoOkEm(app) }.logFailure("TvLauncher.Falhas", "ultimoBackup").getOrDefault(0L),
            backupDesde = runCatching { BackupNoturno.ligadoDesde(app) }.logFailure("TvLauncher.Falhas", "backupDesde").getOrDefault(0L),
        )
    }

    fun atuais(ctx: Context, comRede: Boolean): List<Falhas.Tipo> = Falhas.detectar(sinais(ctx, comRede))

    /**
     * A hora do cabeçalho "Date" de um endereço do Google feito para isso (resposta vazia). TLS como sempre: se o
     * certificado "ainda não vale" ou "já venceu", é o relógio da TV que está fora (nunca desligamos a verificação).
     */
    private fun horaDaInternet(): Pair<Long?, Boolean> = try {
        Http.call(Http.Request("https://www.google.com/generate_204", method = "HEAD", connectMs = 5000, readMs = 5000,
            userAgent = null)) { r -> HttpDate.parse(r.header("Date")) to false }
    } catch (e: Exception) {
        var x: Throwable? = e
        var cert = false
        while (x != null) {
            if (x is java.security.cert.CertificateNotYetValidException || x is java.security.cert.CertificateExpiredException) cert = true
            x = x.cause
        }
        null to cert
    }

    private fun id(ctx: Context, t: Falhas.Tipo, parte: String): Int =
        ctx.resources.getIdentifier("elv_f_${t.name.lowercase()}_$parte", "string", ctx.packageName)

    fun frase(ctx: Context, t: Falhas.Tipo) = ctx.getString(id(ctx, t, "frase"))
    fun causa(ctx: Context, t: Falhas.Tipo) = ctx.getString(id(ctx, t, "causa"))
    fun botao(ctx: Context, t: Falhas.Tipo) = ctx.getString(id(ctx, t, "botao"))

    /** O botão. [outroCanal] = o que "Ver outro canal" faz (só o player sabe abrir a lista). */
    fun consertar(a: Activity, t: Falhas.Tipo, outroCanal: (() -> Unit)? = null) {
        try {
            when (Falhas.conserto(t)) {
                Falhas.Conserto.OUTRO_CANAL -> outroCanal?.invoke()
                Falhas.Conserto.ABRIR_CONTA -> a.startActivity(TvScreens.intent(a, TvScreens.CONFIG)
                    .putExtra(TvScreens.CONFIG_EXTRA_TAB, TvScreens.CONFIG_TAB_ACCOUNT))
                Falhas.Conserto.ACERTAR_RELOGIO -> a.startActivity(Intent(Settings.ACTION_DATE_SETTINGS))
                Falhas.Conserto.LIBERAR_ESPACO -> a.startActivity(Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS))
                Falhas.Conserto.RELIGAR_SHELL -> {
                    TvShell.ensure(a, "falha 2.3", evenIfFine = true)
                    TvNotice.quick(a.applicationContext, botao(a, t), a.getString(R.string.elv_f_religando))
                }
                Falhas.Conserto.ENTRAR_TUNEL -> a.startActivity(TvScreens.intent(a, TvScreens.CONFIG)
                    .putExtra(TvScreens.CONFIG_EXTRA_TAB, TvScreens.CONFIG_TAB_REMOTE))
                Falhas.Conserto.REFAZER_BACKUP -> a.startActivity(TvScreens.intent(a, TvScreens.NIGHTLY_BACKUP))
            }
        } catch (e: Exception) { Log.w(TAG, "conserto de $t: ${e.javaClass.simpleName}") }
    }

    /** Caixa com a frase, a causa e o botão (OK conserta, Voltar fecha). */
    fun mostrar(a: Activity, t: Falhas.Tipo, outroCanal: (() -> Unit)? = null): CaixaTv.Janela? {
        if (a.isFinishing) return null
        return CaixaTv(a).setTitle(frase(a, t)).setMessage(causa(a, t))
            .setPositiveButton(botao(a, t)) { _, _ -> consertar(a, t, outroCanal) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** `EXTRAS --es o falhas`: os estados de agora, com a frase (para o roteiro e o dia do caos, 21.6). */
    fun textoAdb(ctx: Context): String {
        // Na thread da tela (o recebedor do adb), sem a pergunta à internet: ela pode levar segundos.
        val l = atuais(ctx, comRede = android.os.Looper.myLooper() != android.os.Looper.getMainLooper())
        return org.json.JSONArray().apply {
            l.forEach { put(org.json.JSONObject().put("tipo", it.name).put("frase", frase(ctx, it)).put("botao", botao(ctx, it))) }
        }.toString(2)
    }
}
