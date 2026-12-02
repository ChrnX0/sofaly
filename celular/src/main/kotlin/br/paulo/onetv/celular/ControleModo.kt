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
    val TODAS = SETAS + listOf(LIGAR, DORMIR, RETROCEDER, AVANCAR)
}
