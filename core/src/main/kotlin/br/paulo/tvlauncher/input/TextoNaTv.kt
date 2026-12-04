package br.paulo.tvlauncher.input

import br.paulo.tvlauncher.ClockAge
import java.text.Normalizer

/**
 * Ideia 56 (14/11/2026): digitar com acento pelo celular e pelo Claude. O `input text` do Android só digita ASCII
 * ("ação" chegava "acao"). Texto com acento agora vai pelo serviço de acessibilidade, que ESCREVE no campo em foco
 * (ACTION_SET_TEXT, DigitarNaTv.kt). Texto só ASCII continua pelo `input text`, que já funcionava em todo app.
 *
 * Puro (sem Android): as regras de qual caminho usar, o que aceitar e como juntar com o que o campo já tem.
 */
object TextoNaTv {
    /**
     * Texto que o painel aceita para o caminho da acessibilidade: letras de qualquer língua (com acento), números,
     * espaço e . , @ _ - (os mesmos símbolos do caminho ASCII), até [max]. Sem shell no meio, mas a mesma lista curta:
     * o painel digita busca e login, não código.
     */
    fun validoPainel(t: String?, max: Int = 100): Boolean =
        t != null && t.length in 1..max && t.all { it.isLetterOrDigit() || it in " .,@_-" || Character.getType(it).let { ty ->
            ty == Character.NON_SPACING_MARK.toInt() || ty == Character.COMBINING_SPACING_MARK.toInt() } }

    /**
     * 03/12/2026 (concorrentes): senha com símbolo (P@ss#1!, $, %, &...) não chegava na TV pelo painel; o app Google TV
     * digita tudo. Este é o texto que SÓ vai pela acessibilidade (ACTION_SET_TEXT escreve no campo, sem shell no meio,
     * então não há o que escapar): qualquer caractere imprimível da língua, até [max]. Fora: controle, quebra de linha,
     * emoji (par substituto) e separadores de linha/parágrafo. NUNCA entra no `input text`.
     */
    /** Teto do que vai pela acessibilidade: o mesmo que o campo do celular e o relay aceitam (500). O `input text` continua em 100. */
    const val MAX_ACESSIBILIDADE = 500

    fun validoSimbolos(t: String?, max: Int = 100): Boolean =
        t != null && t.length in 1..max && t.none {
            Character.isISOControl(it) || Character.isSurrogate(it) || it == '\u2028' || it == '\u2029'
        }

    /** Para o MCP: qualquer texto imprimível (sem caractere de controle) até [max]. */
    fun validoMcp(t: String?, max: Int): Boolean = t != null && t.length in 1..max && t.none { Character.isISOControl(it) }

    /** Tem algo fora do ASCII imprimível? Então precisa da acessibilidade. */
    fun precisaAcessibilidade(t: String): Boolean = t.any { it.code < 0x20 || it.code > 0x7E }

    /** Plano B sem acessibilidade (serviço desligado ou nenhum campo em foco): "ação" -> "acao". O que sobrar fora do ASCII sai. */
    fun semAcento(t: String): String =
        Normalizer.normalize(t, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").filter { it.code in 0x20..0x7E }

    /**
     * O texto final do campo: o que já está lá + o novo. [mostrandoDica] = o campo mostra só a dica cinza ("Buscar"),
     * que o Android devolve como se fosse o texto: aí o campo conta como vazio. Normalizado em NFC ("a" + acento = "á").
     */
    fun juntar(atual: CharSequence?, mostrandoDica: Boolean, novo: String): String =
        Normalizer.normalize((if (mostrandoDica || atual == null) "" else atual.toString()) + novo, Normalizer.Form.NFC)

    /**
     * Campo de senha que já tem texto: NÃO dá para juntar (02/12/2026, caça de defeitos). Num campo de senha o Android
     * devolve à acessibilidade o texto MASCARADO ("•••"), não as letras de verdade; juntar "•••" + "#" e gravar com
     * ACTION_SET_TEXT trocava a senha inteira por bolinhas. Acontecia no "ao vivo" (letras pelo `input text`, o símbolo
     * ou a letra com acento pela acessibilidade). Vazio ou mostrando só a dica, o campo não tem nada a perder.
     */
    fun senhaComTexto(senha: Boolean, atual: CharSequence?, mostrandoDica: Boolean): Boolean =
        senha && !mostrandoDica && !atual.isNullOrEmpty()

    /** Ideia 57: espera entre dois avisos "Digitar na TV" do mesmo app (o foco pula entre campos da mesma tela). */
    const val ESPERA_AVISO_MS = 60_000L

    /** Avisa o celular se o campo é editável e não é o mesmo app avisado há menos de [ESPERA_AVISO_MS]. */
    fun deveAvisarCelular(editavel: Boolean, pacote: String, ultimoPacote: String, ultimo: Long, agora: Long): Boolean =
        editavel && pacote.isNotEmpty() && (pacote != ultimoPacote || ClockAge.of(ultimo, agora) >= ESPERA_AVISO_MS)
}
