package br.paulo.tvlauncher.home

import br.paulo.tvlauncher.settings.IconPalette
import br.paulo.tvlauncher.settings.SystemLook

/**
 * A pele dos cards da barra única (vidro, ícone na cor dele, borda creme). Nasceu das Fileiras (26/11/2026), que saíram da
 * HOME em 01/12/2026 (Paulo: a tela inicial é só a barra única); sobrou aqui o que a barra usa: as medidas de fábrica dos
 * cards com a pele e o jeito de pintar os itens nossos (TV, Séries, Ferramentas...) conforme o tema do sistema.
 */
object CardSkin {
    /** Card de fábrica (dp) no tamanho médio: a barra escala por [StripHome.Size]. */
    const val CARD_W = 128f
    const val CARD_H = 72f
    /** Espaço entre os cards (dp), cantos (dp) e quanto o card em foco cresce. */
    const val GAP = 8f
    const val CORNERS = 8f
    const val FOCUS_K = 1.3f

    /**
     * Tema do sistema (28/11/2026, Paulo: o tema vale em TODO o sistema) nos itens nossos. Aconchego: placa grafite e o traço
     * na cor exclusiva do ícone. Azulejos: a placa na cor do ícone e o traço escuro. Vidro: placa de vidro e o traço creme.
     * [manterNoFoco] = o ícone não vira laranja no foco (a cor é dele).
     */
    data class OwnLook(val placa: Int?, val tinta: Int?, val manterNoFoco: Boolean, val borda: Int = 0)

    /** Fio claro em volta da placa de vidro: sem ele o vidro some sobre a foto (fotos de 28/11/2026). */
    const val VIDRO_FIO = 0x33FFFFFF

    fun ownLook(look: SystemLook, tipo: String): OwnLook {
        val cor = IconPalette.cor(tipo)
        return when {
            look.iconeEmAzulejo -> OwnLook(cor, br.paulo.tvlauncher.DesignTokens.NIGHT, true)
            look.iconeColorido && look.vidro -> OwnLook(look.caixa, cor, true, VIDRO_FIO)
            look.iconeColorido -> OwnLook(null, cor, true)
            else -> OwnLook(look.caixa, null, false, VIDRO_FIO)
        }
    }
}
