package br.paulo.tvlauncher

import android.view.View
import android.widget.TextView
import br.paulo.tvlauncher.resources.R

/**
 * O nome do pôster de Filmes e Séries para o leitor de tela e a automação (caça de 03/12/2026): o título, o selo de
 * legendado e a etiqueta, nessa ordem e só o que está à vista. Escrito no getView (a grade recicla os pôsteres, e o nome
 * escrito some quando o pôster chega, então não dá para ler os filhos na hora).
 */
object PosterName {
    /** O selo "LEG"/"SUB" é lido por extenso ("Legendado"): a sigla solta não diz nada ao ouvido. */
    fun of(nome: TextView, selo: TextView, etiqueta: TextView, naLista: Boolean = false): String = listOfNotNull(
        nome.text.toString(),
        if (selo.visibility == View.VISIBLE) selo.context.getString(R.string.idioma_legendado) else null,
        etiqueta.text?.toString()?.takeIf { etiqueta.visibility == View.VISIBLE && it.isNotBlank() },
        // A ★ do canto é só desenho: o leitor de tela diz "na sua lista" no lugar dela.
        if (naLista) nome.context.getString(R.string.filmes_na_lista) else null,
    ).joinToString(", ")
}
