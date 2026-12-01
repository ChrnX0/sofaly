package br.paulo.tvlauncher.home

import android.content.Context
import br.paulo.tvlauncher.settings.Extras

/**
 * O jeito da tela inicial. Desde 01/12/2026 (Paulo: "a tela inicial é só a barra única") a HOME tem um jeito só, [Mode.STRIP]
 * ([StripHome]); a barra embaixo e as Fileiras foram apagadas e a escolha saiu do Ajuste fino, do painel e do adb.
 *
 * Quem estava em outro jeito passa sozinho para a barra única na próxima abertura do app ([migrarParaBarraUnica]): a pref
 * velha é regravada, nada quebra. A pref continua a existir só porque a cruz ([Mode.CROSS]) e as Fileiras da CruzOuvir
 * (Rádio, Podcasts, Jogos; [rows]) ainda moram no código até a limpeza seguinte, e os testes de tela as ligam por ela.
 */
object BottomBar {
    const val KEY = "home_bottom_bar"
    /**
     * Os jeitos que ainda existem no código, com o número que a pref sempre guardou (0 cruz, 2 barra única, 3 Fileiras; o 1,
     * a barra embaixo, saiu e lê como barra única).
     */
    enum class Mode(val stored: Int) { CROSS(0), STRIP(2), ROWS(3) }
    val DEFAULT = Mode.STRIP
    fun mode(ctx: Context): Mode = Mode.entries.firstOrNull { it.stored == Extras.numero(ctx, KEY, DEFAULT.stored) } ?: DEFAULT
    /** Só os testes de tela ligam outro jeito; o app inteiro volta à barra única na próxima abertura. */
    fun setMode(ctx: Context, m: Mode) = Extras.definirNumero(ctx, KEY, m.stored)
    fun strip(ctx: Context): Boolean = mode(ctx) == Mode.STRIP
    /** As Fileiras da CruzOuvir (a HOME não as tem mais). */
    fun rows(ctx: Context): Boolean = mode(ctx) == Mode.ROWS

    /** Roda no início do processo: quem tinha cruz, barra embaixo ou Fileiras fica na barra única. */
    fun migrarParaBarraUnica(ctx: Context) {
        if (Extras.numero(ctx, KEY, DEFAULT.stored) != DEFAULT.stored) Extras.definirNumero(ctx, KEY, DEFAULT.stored)
    }

    /** A cor da categoria (a mesma das prateleiras de "Todos os apps"); Ferramentas fica com o âmbar. */
    fun cor(c: CruzLogica.Categoria?): Int = when (c) {
        CruzLogica.Categoria.ASSISTIR -> br.paulo.tvlauncher.DesignTokens.WORLD_WATCH
        CruzLogica.Categoria.OUVIR -> br.paulo.tvlauncher.DesignTokens.WORLD_LISTEN
        CruzLogica.Categoria.JOGAR -> br.paulo.tvlauncher.DesignTokens.WORLD_PLAY
        CruzLogica.Categoria.APLICATIVOS -> br.paulo.tvlauncher.DesignTokens.WORLD_APPS
        else -> br.paulo.tvlauncher.DesignTokens.WORLD_CONTINUE
    }
}
