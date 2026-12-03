package br.paulo.tvlauncher.player

import android.content.Context
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.ListView

/**
 * ListView que só diz "selecionada" (acessibilidade) na linha do cursor quando ELA tem o foco.
 *
 * Sem toque (TV) cada ListView guarda a sua posição selecionada para sempre, e o Android marca no nó a linha dessa
 * posição mesmo com o foco em outra lista (AbsListView.onInitializeAccessibilityNodeInfoForItem não olha o foco). Na
 * tela de canais isso dava uma linha "selecionada" por lista: Favoritos, Esportes, a categoria A-Z e o canal (Sala,
 * 03/12/2026: "Esportes" e "Dc Comics 24 Horas" juntas no dump). Quem lê o nó (leitor de tela, elementos_na_tela)
 * achava o cursor no lugar errado. Aqui: lista sem foco = nenhuma linha selecionada, e sem a ação de limpar seleção.
 *
 * Só o nó muda: o desenho (View.isSelected, que a ListView já liga só com foco) e a posição (setSelection) ficam como
 * estão. Usada pelas três listas da ColunaCategorias e pela lista de canais da PlayerListaTela.
 */
open class FocusSelectionListView(context: Context) : ListView(context) {
    override fun onInitializeAccessibilityNodeInfoForItem(view: View, position: Int, info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfoForItem(view, position, info)
        if (!hasFocus()) {
            info.isSelected = false
            info.removeAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLEAR_SELECTION)
        }
    }
}
