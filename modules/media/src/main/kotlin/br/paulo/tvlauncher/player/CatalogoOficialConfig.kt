package br.paulo.tvlauncher.player

import android.content.Context
import br.paulo.tvlauncher.BuildConfig
import br.paulo.tvlauncher.PlayPolicy
import br.paulo.tvlauncher.Prefs

/**
 * A chave e a escolha de países do catálogo oficial de TV ao vivo (01/12/2026).
 *
 * Porquê: o catálogo ([CanalOficiais]) entra no mesmo funil de canais do player, do painel, da voz e do parental;
 * quem não quer canais que não cadastrou precisa poder desligar, e quem mora fora do Brasil quer só os do seu país.
 * Para quê: TV ao vivo grátis sem conta, mas sob controle da pessoa. Como: duas chaves em "player" (já vão no backup
 * completo): `oficial_ligado` (padrão ligado, e a lista de fábrica nasce vazia, então nada muda até um canal entrar) e
 * `oficial_paises` (códigos separados por vírgula; vazio = todos). Na versão da Play o catálogo fica desligado
 * ([PlayPolicy.Power.OFFICIAL_CATALOG]).
 */
object CatalogoOficialConfig {
    private const val LIGADO = "oficial_ligado"
    private const val PAISES = "oficial_paises"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(Prefs.PLAYER, Context.MODE_PRIVATE)

    fun existe(): Boolean = PlayPolicy.allowed(PlayPolicy.Power.OFFICIAL_CATALOG, BuildConfig.PLAY)

    fun ligado(ctx: Context): Boolean = existe() && prefs(ctx).getBoolean(LIGADO, true)

    fun ligar(ctx: Context, sim: Boolean) { prefs(ctx).edit().putBoolean(LIGADO, sim).apply() }

    fun paises(ctx: Context): Set<String> =
        prefs(ctx).getString(PAISES, "").orEmpty().split(',').map { it.trim().lowercase() }.filter { it.length == 2 }.toSet()

    fun escolherPaises(ctx: Context, paises: Set<String>) {
        prefs(ctx).edit().putString(PAISES, paises.map { it.trim().lowercase() }.filter { it.length == 2 }.sorted().joinToString(",")).apply()
    }

    /** O que entra no funil de canais: nada se desligado (ou na Play); senão a lista de fábrica nos países escolhidos. */
    fun lista(ctx: Context): List<CanalOficial> =
        if (!ligado(ctx)) emptyList() else CanalOficiais.dosPaises(CanalOficiais.DE_FABRICA, paises(ctx))
}
