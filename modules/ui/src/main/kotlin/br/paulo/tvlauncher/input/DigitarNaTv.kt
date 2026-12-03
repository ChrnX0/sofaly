package br.paulo.tvlauncher.input

import br.paulo.tvlauncher.TvAccessibility
import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Ideia 56: escreve [texto] no campo em foco pela acessibilidade (AutorizaShizukuService). Regras em TextoNaTv.
 * [escrever] devolve true se o Android aceitou. False = serviço desligado, nenhum campo editável em foco, campo de senha
 * que já tem texto ([TextoNaTv.senhaComTexto]) ou o app recusou; quem chama decide o plano B (o `input text` sem acento).
 */
object DigitarNaTv {
    enum class Resultado { ESCRITO, SEM_CAMPO, SENHA_COM_TEXTO }

    fun escrever(texto: String): Boolean = tentar(texto) == Resultado.ESCRITO

    fun tentar(texto: String): Resultado {
        val servico = TvAccessibility.service ?: return Resultado.SEM_CAMPO
        val campo = runCatching { servico.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) }.getOrNull() ?: return Resultado.SEM_CAMPO
        if (!campo.isEditable) return Resultado.SEM_CAMPO
        // Senha com texto: o que a acessibilidade lê é "•••"; juntar e gravar trocaria a senha por bolinhas.
        if (TextoNaTv.senhaComTexto(campo.isPassword, campo.text, campo.isShowingHintText)) return Resultado.SENHA_COM_TEXTO
        val final = TextoNaTv.juntar(campo.text, campo.isShowingHintText, texto)
        val ok = campo.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, final)
        })
        // Cursor no fim, como quem digitou: a próxima letra (modo ao vivo) e o "apagar" mexem no lugar certo.
        if (ok) runCatching {
            campo.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, Bundle().apply {
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, final.length)
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, final.length)
            })
        }
        return if (ok) Resultado.ESCRITO else Resultado.SEM_CAMPO
    }

    /** O campo em foco é uma senha que já tem texto? (o MCP pergunta depois de um [escrever] recusado). */
    fun senhaComTexto(): Boolean {
        val campo = runCatching { TvAccessibility.service?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) }.getOrNull() ?: return false
        return campo.isEditable && TextoNaTv.senhaComTexto(campo.isPassword, campo.text, campo.isShowingHintText)
    }
}
