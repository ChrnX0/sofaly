package br.paulo.tvlauncher.privilege

import android.content.Context

/**
 * O shell próprio já funcionou alguma vez nesta TV? (refatoração G, 02/12/2026: era SaudeAcesso.shellEsperado.) Desceu
 * para o :system porque os perfis de app, os recursos e a Sofy perguntam isso sem precisar do vigia (SaudeAcesso, no
 * :ui). Mesma preferência de antes: nada muda na TV. Quem grava é o SaudeAcesso.registrarShell, no primeiro comando que
 * volta.
 */
object ShellHealth {
    const val PREFS = "saude_acesso"
    const val KEY_WORKED = "shell_ja_funcionou"

    /** Um pareamento deu certo nesta TV (GuardiaoShizuku.parear): o 1º comando logo depois pode conectar. */
    const val KEY_PAIRED = "shell_pareado"

    fun expected(ctx: Context): Boolean = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_WORKED, false)

    fun paired(ctx: Context): Boolean = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_PAIRED, false)

    fun markPaired(ctx: Context) {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!p.getBoolean(KEY_PAIRED, false)) p.edit().putBoolean(KEY_PAIRED, true).apply()
    }

    /**
     * Pode falar com o adb local? (Revisão 03/12/2026: o build da Play instalado do zero lia o motivo do boot pelo shell
     * e a libadb tentava TLS numa TV nunca pareada: AdbPairingRequiredException no logcat.) Só se o shell já funcionou
     * ou se acabou de parear; [forced] = pedido explícito (migração de pacote). Vale para todo build.
     */
    fun mayConnect(worked: Boolean, paired: Boolean, forced: Boolean = false): Boolean = forced || worked || paired

    fun mayConnect(ctx: Context, forced: Boolean = false): Boolean = forced || mayConnect(expected(ctx), paired(ctx))
}
