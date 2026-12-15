package br.paulo.onetv.celular

import android.content.Context
import android.view.View
import android.view.accessibility.AccessibilityManager
import android.widget.TextView
import java.util.WeakHashMap

/**
 * Leitor de tela (TalkBack): a linha de situação das telas troca de texto sozinha (TV sem resposta, fora de casa, enviado,
 * falhou) e o leitor não fala uma troca de texto. `dizer` põe o texto e o anuncia uma vez por mudança, só com o leitor
 * ligado. Sem `accessibilityLiveRegion` de propósito: a linha do envio muda a cada passo e uma região viva falaria cada
 * porcentagem (regra do CLAUDE.md: anunciar a mudança real, uma vez). Texto vazio só limpa e zera a memória.
 */
object Anuncio {
    private val ultimo = WeakHashMap<View, String>()

    fun leitorLigado(c: Context): Boolean =
        (c.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager)?.isEnabled == true

    fun dizer(v: TextView, texto: CharSequence) {
        v.text = texto
        val t = texto.toString()
        if (t.isEmpty()) { ultimo.remove(v); return }
        if (ultimo[v] == t || !leitorLigado(v.context)) return
        ultimo[v] = t
        v.announceForAccessibility(t)
    }
}

/** Atalho: `situacao.dizer(getString(...))`. */
fun TextView.dizer(texto: CharSequence) = Anuncio.dizer(this, texto)
