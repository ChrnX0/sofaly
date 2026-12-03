package br.paulo.tvlauncher.telas

import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.TextView

/**
 * Elevação 16.1 (17/11/2026): o que o leitor de tela do sistema (TalkBack) diria em cada elemento que recebe foco.
 * Um elemento focável sem nome (sem descrição, sem texto e sem texto nos filhos) vira "semNome" na referência das
 * telas; um caso novo quebra o teste. O nome segue a regra do TalkBack: descrição da view, senão o texto dela, senão
 * os textos dos filhos que não são focáveis.
 */
object LeitorTela {
    fun nome(v: View): String {
        v.contentDescription?.takeIf { it.isNotBlank() }?.let { return it.toString() }
        val info = AccessibilityNodeInfo.obtain()
        v.onInitializeAccessibilityNodeInfo(info)
        info.contentDescription?.takeIf { it.isNotBlank() }?.let { return it.toString() }
        info.text?.takeIf { it.isNotBlank() }?.let { return it.toString() }
        if (v is TextView && v.text.isNotBlank()) return v.text.toString()
        if (v is ViewGroup) {
            val partes = mutableListOf<String>()
            fun andar(g: ViewGroup) {
                for (i in 0 until g.childCount) {
                    val c = g.getChildAt(i)
                    if (c.visibility != View.VISIBLE || c.isFocusable) continue
                    c.contentDescription?.takeIf { it.isNotBlank() }?.let { partes += it.toString() }
                        ?: (c as? TextView)?.text?.takeIf { it.isNotBlank() }?.let { partes += it.toString() }
                    if (c is ViewGroup && c.contentDescription.isNullOrBlank()) andar(c)
                }
            }
            andar(v)
            if (partes.isNotEmpty()) return partes.joinToString(", ")
        }
        return ""
    }

    /**
     * O nome que o NÓ do elemento leva, sem juntar os textos dos filhos (caça de 03/12/2026, árvore de acessibilidade da
     * Sala): é o que a automação (MCP elementos_na_tela) e o TalkBack da TV recebem. Cartões, botões da ficha e linhas
     * que só tinham texto nos filhos vinham com o nó vazio, e o [nome] acima (que junta os filhos) não pegava. Vazio = sem nome.
     */
    fun nomeDoNo(v: View): String {
        v.contentDescription?.takeIf { it.isNotBlank() }?.let { return it.toString() }
        val info = v.createAccessibilityNodeInfo()
        info.contentDescription?.takeIf { it.isNotBlank() }?.let { return it.toString() }
        info.text?.takeIf { it.isNotBlank() }?.let { return it.toString() }
        info.hintText?.takeIf { it.isNotBlank() }?.let { return it.toString() }
        if (v is TextView && v.text.isNotBlank()) return v.text.toString()
        return ""
    }

    /**
     * Elementos que o controle alcança com o nó sem nome ([nomeDoNo] vazio): os focáveis e os itens das listas e grades
     * (o item de um ListView/GridView não é focável, a lista é, mas cada item é um nó que o leitor lê).
     */
    fun semNomeNoNo(raiz: View): List<String> {
        val achados = ArrayList<String>()
        fun descrever(v: View): String {
            val id = runCatching { if (v.id != View.NO_ID) v.resources.getResourceEntryName(v.id) else null }.getOrNull()
            val dentro = (v as? ViewGroup)?.let { LeitorTela.nome(it) }.orEmpty()
            return "${v.javaClass.simpleName}${id?.let { "#$it" }.orEmpty()} (textos dentro: \"$dentro\")"
        }
        fun andar(v: View, itemDeLista: Boolean) {
            if (v.visibility != View.VISIBLE) return
            val lista = v is android.widget.AbsListView
            val rolagem = lista || v is android.widget.ScrollView || v is android.widget.HorizontalScrollView ||
                v.javaClass.name.contains("RecyclerView")
            val conta = (itemDeLista || (v.isFocusable && !rolagem)) && v.importantForAccessibility != View.IMPORTANT_FOR_ACCESSIBILITY_NO &&
                v.importantForAccessibility != View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            if (conta && nomeDoNo(v).isBlank()) achados += descrever(v)
            if (v is ViewGroup) for (i in 0 until v.childCount) {
                val c = v.getChildAt(i)
                // Item de lista que é só cabeçalho (desligado, o controle pula) não conta.
                val item = lista && (v as android.widget.AbsListView).adapter?.let { ad ->
                    val p = v.getPositionForView(c)
                    p >= 0 && p < ad.count && ad.isEnabled(p)
                } == true
                andar(c, item)
            }
        }
        andar(raiz, false)
        return achados
    }

    fun semNome(raiz: View): Set<String> {
        val achados = mutableSetOf<String>()
        val dp = raiz.resources.displayMetrics.density
        fun andar(v: View) {
            if (v.visibility != View.VISIBLE || v.width == 0) return
            // Rolagem é recipiente (o leitor anuncia o que está dentro), não um elemento a nomear.
            val rolagem = v is android.widget.ScrollView || v is android.widget.HorizontalScrollView || v is android.widget.AbsListView ||
                v.javaClass.name.contains("RecyclerView")
            if (!rolagem && v.isFocusable && v.importantForAccessibility != View.IMPORTANT_FOR_ACCESSIBILITY_NO && nome(v).isBlank()) {
                val pos = IntArray(2).also { v.getLocationInWindow(it) }
                achados += "${v.javaClass.simpleName} ${(v.width / dp).toInt()}x${(v.height / dp).toInt()}dp em ${(pos[0] / dp).toInt()},${(pos[1] / dp).toInt()}"
            }
            if (v is ViewGroup) for (i in 0 until v.childCount) andar(v.getChildAt(i))
        }
        andar(raiz)
        return achados
    }
}
