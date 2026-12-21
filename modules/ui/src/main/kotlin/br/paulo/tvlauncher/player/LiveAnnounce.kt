package br.paulo.tvlauncher.player

import android.content.Context
import android.view.View
import android.view.accessibility.AccessibilityManager

// Avisos de mudança de estado para o leitor de tela nos players (carregando, pronto, erro, troca de canal, play/pausa).
// Os textos da tela só apareciam; quem usa leitor de tela não ouvia nada. Cada mudança real é dita uma vez (sem região
// viva num contêiner, ver CLAUDE.md) e só com o leitor ligado. Tudo roda na thread principal.
object LiveAnnounce {
    private val ultimo = java.util.WeakHashMap<View, String>()

    private fun ligado(v: View): Boolean =
        (v.context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager)?.isEnabled == true

    /** Diz [texto] se for diferente do último dito por [v]; o mesmo texto seguido não repete. */
    fun say(v: View, texto: String) {
        if (texto.isBlank() || ultimo[v] == texto) return
        ultimo[v] = texto
        if (ligado(v)) v.announceForAccessibility(texto)
    }

    /** Play/pausa: pausar diz [pausado]; voltar a tocar só diz [tocando] se antes tinha dito [pausado] (o primeiro play não repete o "pronto"). */
    fun toggle(v: View, tocando: Boolean, pausado: String, tocandoTxt: String) {
        if (!tocando) say(v, pausado) else if (ultimo[v] == pausado) say(v, tocandoTxt)
    }

    /** Fim de um aviso: se [v] tinha dito algo (carregando, erro), diz [pronto] uma vez e zera, para o próximo aviso falar de novo. */
    fun ready(v: View, pronto: String) {
        if (ultimo.remove(v) == null) return
        if (ligado(v)) v.announceForAccessibility(pronto)
    }

    /** O aviso sumiu sem "pronto" (ex.: some sozinho): só esquece o último texto. */
    fun forget(v: View) { ultimo.remove(v) }
}
