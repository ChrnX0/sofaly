package br.paulo.tvlauncher.player

import android.content.Context
import br.paulo.tvlauncher.Prefs

/**
 * O que o player de vídeo guarda nas prefs "player" (refatoração G, 04/12/2026): atraso da legenda por vídeo, tamanho
 * da legenda (vale para todos) e a abertura marcada por série. As chaves estavam escritas à mão na VodActivity, no
 * VodSkipAndSync e no VodPlayback; agora moram aqui, iguais às de antes ("atraso:<vídeo>", "legenda_sp",
 * "abertura:<série>"). [ctx] é o da tela: no :player ela embrulha as prefs para o processo dono (CrossProcessPrefs).
 * Lê e grava disco: fora da thread da tela.
 */
internal object VodSettings {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences(Prefs.PLAYER, Context.MODE_PRIVATE)

    /** Atraso da legenda do vídeo [video] em ms (0 = nenhum). */
    fun subtitleDelay(ctx: Context, video: String): Long = prefs(ctx).getLong("atraso:$video", 0L)
    fun setSubtitleDelay(ctx: Context, video: String, ms: Long) { prefs(ctx).edit().putLong("atraso:$video", ms).apply() }
    fun clearSubtitleDelay(ctx: Context, video: String) { prefs(ctx).edit().remove("atraso:$video").apply() }

    /** Tamanho da legenda (sp) escolhido no ▼, já conferido ([FimDoVideo.tamanhoLegenda]). */
    fun subtitleSizeSp(ctx: Context): Int = FimDoVideo.tamanhoLegenda(prefs(ctx).getInt("legenda_sp", FimDoVideo.LEGENDA_PADRAO))
    fun setSubtitleSizeSp(ctx: Context, sp: Int) { prefs(ctx).edit().putInt("legenda_sp", sp).apply() }

    /** A abertura marcada na série [serie] (a chave de idioma da série), ou null. */
    fun intro(ctx: Context, serie: String): AberturaSerie.Marca? = AberturaSerie.deTexto(prefs(ctx).getString(AberturaSerie.chave(serie), null))
    fun setIntro(ctx: Context, serie: String, m: AberturaSerie.Marca?) {
        val e = prefs(ctx).edit()
        if (m == null) e.remove(AberturaSerie.chave(serie)) else e.putString(AberturaSerie.chave(serie), AberturaSerie.paraTexto(m))
        e.apply()
    }
}
