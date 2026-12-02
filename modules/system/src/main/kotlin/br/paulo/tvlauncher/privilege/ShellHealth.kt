package br.paulo.tvlauncher.privilege

import android.content.Context
import org.json.JSONObject

/**
 * O shell próprio já funcionou alguma vez nesta TV? (refatoração G, 02/12/2026: era SaudeAcesso.shellEsperado.) Desceu
 * para o :system porque os perfis de app, os recursos e a Sofy perguntam isso sem precisar do vigia, que fica no :app.
 * Mesma preferência de antes: nada muda na TV. Quem grava é o SaudeAcesso.registrarShell, no primeiro comando que volta.
 */
object ShellHealth {
    const val PREFS = "saude_acesso"
    const val KEY_WORKED = "shell_ja_funcionou"

    fun expected(ctx: Context): Boolean = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_WORKED, false)

    /**
     * Minutos desde que o shell caiu (mínimo 1), para o aviso aberto por quem dependia dele agora (o tile Protetor do
     * painel rápido). Quem sabe é o vigia (SaudeAcesso.minutosForaShell, no :app), ligado aqui pelo CoreHooks; sem ele, 1.
     */
    @Volatile var minutesDown: (Context) -> Int = { 1 }

    /** O relatório do vigia (SaudeAcesso.json, no :app) para o estado_tv do MCP. Ligado pelo CoreHooks; sem ele, null. */
    @Volatile var report: (Context) -> JSONObject? = { null }

    /** A nossa HOME está na frente agora, pelo vigia das janelas (SaudeAcesso.naHome)? Ligado pelo CoreHooks; sem ele, false. */
    @Volatile var homeInFront: (Context) -> Boolean = { false }
}
