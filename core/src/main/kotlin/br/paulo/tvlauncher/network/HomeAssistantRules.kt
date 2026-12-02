package br.paulo.tvlauncher.network

/**
 * O catálogo fechado da Casa (Home Assistant): que aparelhos e que serviços a TV aceita acionar. Refatoração G
 * (02/12/2026): era o CasaHA.DOMINIOS/idValido/servico (o CasaHA mora no :ui); desceu para o catálogo de ações da IA
 * (ComandosIa, no :system) conferir "casa" sem enxergar o CasaHA. O CasaHA repassa para cá: a regra é uma só.
 */
object HomeAssistantRules {
    val DOMAINS = setOf("light", "switch", "fan", "cover", "scene", "script", "input_boolean", "climate")

    private val ID = Regex("^[a-z_]+\\.[a-z0-9_]{1,100}$")

    fun isValidId(id: String): Boolean = ID.matches(id)

    /** (domínio do serviço, serviço) para a ação pedida, ou null se a combinação não é permitida. Pura. */
    fun service(id: String, action: String): Pair<String, String>? {
        if (!isValidId(id)) return null
        val d = id.substringBefore('.')
        if (d !in DOMAINS) return null
        return when {
            d == "scene" || d == "script" -> if (action == "ligar") d to "turn_on" else null
            d == "climate" -> when (action) { "ligar" -> d to "turn_on"; "desligar" -> d to "turn_off"; else -> null }   // sem "alternar": quem chama decide pelo estado
            d == "cover" -> when (action) { "ligar" -> d to "open_cover"; "desligar" -> d to "close_cover"; "alternar" -> d to "toggle"; else -> null }
            else -> when (action) { "ligar" -> d to "turn_on"; "desligar" -> d to "turn_off"; "alternar" -> d to "toggle"; else -> null }
        }
    }
}
