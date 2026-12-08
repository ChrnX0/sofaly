package br.paulo.tvlauncher

/**
 * Ficha de um app na Play Store (07/12/2026). Na versão da Play não se instala APK de fora (INSTALL_APK fica fora,
 * a loja só dá REQUEST_INSTALL_PACKAGES a quem instala apps como função principal): em vez de só recusar, o launcher
 * abre a ficha do app na Play Store e a pessoa instala por lá. Lógica pura: só monta o endereço e valida o pacote.
 */
object PlayListing {
    // Nome de pacote Android: segmentos separados por ponto, cada um começa por letra. Barra o que viraria outro endereço.
    private val PACOTE = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+$")

    fun valido(pacote: String?): Boolean = pacote != null && pacote.length <= 200 && PACOTE.matches(pacote)

    /** Endereço que o app da Play Store da TV abre direto na ficha; null se [pacote] não for um nome de pacote. */
    fun market(pacote: String?): String? = if (valido(pacote)) "market://details?id=$pacote" else null

    /** Mesma ficha pelo navegador, para TV sem o app da Play Store. */
    fun web(pacote: String?): String? = if (valido(pacote)) "https://play.google.com/store/apps/details?id=$pacote" else null
}
