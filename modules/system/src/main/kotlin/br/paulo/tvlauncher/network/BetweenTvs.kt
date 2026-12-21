package br.paulo.tvlauncher.network

import android.content.Context
import android.net.Uri
import br.paulo.tvlauncher.optText
import org.json.JSONArray

/**
 * A parte de "entre TVs" que o processo do player também usa (Refatoração G, 02/12/2026): o opt-in "TVs da família" e a
 * lista de quem pode assistir junto. O resto (túnel, chamadas para a outra TV, sessão) fica no EntreTvs, no :ui.
 */
object BetweenTvs {
    private const val PREFS = "entre_tvs"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** O opt-in "TVs da família" (Configurações › Família › Família conectada). Desligado de fábrica. */
    fun on(ctx: Context): Boolean = prefs(ctx).getBoolean("ligado", false)

    /**
     * Só grava a escolha; quem religa o servidor e o túnel é o EntreTvs.definir. apply(): vem do clique na tela, e a
     * memória já muda na hora (o player lê pelo JuntoTvsProvider, não por este arquivo).
     */
    fun save(ctx: Context, on: Boolean) { prefs(ctx).edit().putBoolean("ligado", on).apply() }

    /** A autoridade do JuntoTvsProvider (no manifesto: ${applicationId}.juntotvs). */
    fun authority(ctx: Context) = "${ctx.packageName}.juntotvs"

    /**
     * Do processo do player: (host, nome) de quem pode assistir junto, contando as casas do relay. O player não tem a
     * lista do túnel: pergunta ao JuntoTvsProvider do processo principal (bloqueia pouco: só lê memória de lá).
     */
    fun forTogether(ctx: Context): List<Pair<String, String>> = try {
        val b = ctx.contentResolver.call(Uri.parse("content://${authority(ctx)}"), "junto", null, null)
        val a = JSONArray(b?.getString("tvs") ?: "[]")
        (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { it.optText("host") to it.optText("nome") }
    } catch (_: Exception) { emptyList() }
}
