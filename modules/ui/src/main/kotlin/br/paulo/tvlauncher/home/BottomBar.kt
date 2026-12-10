package br.paulo.tvlauncher.home

import android.content.Context
import br.paulo.tvlauncher.settings.Extras

/**
 * O jeito da tela inicial. Desde 01/12/2026 (Paulo: "a tela inicial é só a barra única") a HOME tem um jeito só
 * ([StripHome]); a barra embaixo, as Fileiras e a cruz da HOME foram apagadas e a escolha saiu do Ajuste fino, do painel e do adb.
 *
 * Quem estava em outro jeito passa sozinho para a barra única na próxima abertura do app ([migrarParaBarraUnica]): a pref
 * velha é regravada, nada quebra. A pref só continua a existir para essa migração e para as cópias de segurança antigas.
 */
object BottomBar {
    const val KEY = "home_bottom_bar"
    /** O número que a pref sempre guardou para a barra única (0 era a cruz, 1 a barra embaixo, 3 as Fileiras). */
    const val BARRA_UNICA = 2

    /** Roda no início do processo: quem tinha cruz, barra embaixo ou Fileiras fica na barra única. */
    fun migrarParaBarraUnica(ctx: Context) {
        if (Extras.numero(ctx, KEY, BARRA_UNICA) != BARRA_UNICA) Extras.definirNumero(ctx, KEY, BARRA_UNICA)
    }

    /** A cor da categoria (a mesma das prateleiras de "Todos os apps"); Ferramentas fica com o âmbar. */
    fun cor(c: CruzLogica.Categoria?): Int = IconeCruz.corUnica ?: when (c) {   // com "Cor única", o tom escolhido
        CruzLogica.Categoria.ASSISTIR -> br.paulo.tvlauncher.DesignTokens.WORLD_WATCH
        CruzLogica.Categoria.OUVIR -> br.paulo.tvlauncher.DesignTokens.WORLD_LISTEN
        CruzLogica.Categoria.JOGAR -> br.paulo.tvlauncher.DesignTokens.WORLD_PLAY
        CruzLogica.Categoria.APLICATIVOS -> br.paulo.tvlauncher.DesignTokens.WORLD_APPS
        else -> br.paulo.tvlauncher.DesignTokens.WORLD_CONTINUE
    }
}
