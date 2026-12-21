package br.paulo.onetv.celular

/**
 * Como o controle nativo recebe o dedo (02/12/2026, comparação com o app do Google TV e o CetusPlay: os dois têm setas
 * em cruz além do deslizar, e botão de ligar/desligar a TV).
 *
 * Porquê: deslizar erra para quem treme a mão ou ainda não pegou o gesto, e num menu de grade um deslize torto anda
 * duas casas. Para quê: um botão alterna entre a área de deslizar e a cruz de setas; a escolha fica gravada no celular.
 * Como: puro, sem Android (ControleModoTest). As teclas são as mesmas do painel da TV (PainelControle.TECLAS).
 */
enum class ControleModo {
    DESLIZAR, SETAS;

    fun outro() = if (this == DESLIZAR) SETAS else DESLIZAR

    companion object {
        /** Lê o que foi gravado; texto desconhecido ou vazio = deslizar (o jeito de antes). */
        fun ler(texto: String?): ControleModo = values().firstOrNull { it.name == texto } ?: DESLIZAR
    }
}

/** Nomes de tecla que o controle manda, iguais aos de PainelControle.TECLAS na TV. */
object ControleTeclas {
    const val LIGAR = "ligar"
    const val DORMIR = "apagar"
    val SETAS = listOf("cima", "baixo", "esquerda", "direita", "ok")
    const val RETROCEDER = "retroceder"
    const val AVANCAR = "avancar"
    // Folha "Mais" (15/12/2026): as teclas raras, agrupadas em Volume, Canal, Energia e Entrada.
    const val CANAL_MAIS = "canal+"
    const val CANAL_MENOS = "canal-"
    const val ENTRADA = "entrada"
    val TODAS = SETAS + listOf(LIGAR, DORMIR, RETROCEDER, AVANCAR, CANAL_MAIS, CANAL_MENOS, ENTRADA)

    /**
     * Botão de volume do celular segurado: o Android repete a tecla ~20 vezes por segundo e cada uma virava um pedido na
     * fila (a TV leva ~1 s por tecla), então o volume seguia subindo muito depois de soltar (caça 02/12/2026). Cada
     * toque novo vai; a repetição só vai quando não há volume ainda a caminho da TV. Pura (ControleModoTest).
     */
    fun mandaVolume(repeticao: Int, pedidosNoAr: Int): Boolean = repeticao == 0 || pedidosNoAr == 0
}
