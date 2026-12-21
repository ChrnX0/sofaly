package br.paulo.tvlauncher

import android.view.View
import android.view.ViewGroup
import android.widget.TextView

/**
 * O que o LEITOR DE TELA ouve das peças do [Estilo]: nome da linha pelos textos e o papel de botão, em arquivo próprio (Refatoração G, 10/12/2026: Estilo.kt tinha 1131 linhas,
 * dividido por assunto). O corpo veio sem mudar uma letra, dentro de `with(Estilo)`, para continuar enxergando as cores,
 * letras e medidas do Estilo pelos mesmos nomes (o mesmo jeito do [StyleList] e do [StyleDialog]). Quem chama continua
 * chamando `Estilo.<função>`: no Estilo cada uma só repassa para cá, com os mesmos padrões.
 */
object StyleReader {
    /**
     * Setas que só desenham o caminho (› nos jeitos comuns; ▸ abre página e ▾ abre opções no guiado): o leitor não as
     * lê. Antes só o › saía, e a Sala falava "Pendrive e armazenamento, Ajustar no celular, …, ▾" (Depuração, 14/12/2026).
     */
    private val SETAS = Regex("[›▸▾▴]")

    fun nomePelosTextos(linha: View) {
        with(Estilo) {
            linha.accessibilityDelegate = object : View.AccessibilityDelegate() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: android.view.accessibility.AccessibilityNodeInfo) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    papelDeBotao(host, info)
                    if (!host.contentDescription.isNullOrEmpty() || !info.text.isNullOrEmpty()) return
                    val nome = textosAVista(host) ?: return
                    info.contentDescription = nome
                }
            }
        }
    }

    fun papelDeBotao(host: View, info: android.view.accessibility.AccessibilityNodeInfo) {
        with(Estilo) {
            if (host.isClickable && !info.isCheckable) info.className = android.widget.Button::class.java.name
        }
    }

    fun comoBotao(v: View) {
        with(Estilo) {
            v.accessibilityDelegate = object : View.AccessibilityDelegate() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: android.view.accessibility.AccessibilityNodeInfo) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    papelDeBotao(host, info)
                }
            }
        }
    }

    fun textosAVista(v: View): String? {
        with(Estilo) {
            val partes = ArrayList<String>()
            fun andar(x: View): Boolean {
                if (x.visibility != View.VISIBLE) return true
                if (x is android.widget.Checkable) return false
                if (x !== v && (x.importantForAccessibility == View.IMPORTANT_FOR_ACCESSIBILITY_NO ||
                        x.importantForAccessibility == View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS)) return true
                if (x is TextView) {
                    (x.contentDescription?.takeIf { it.isNotBlank() } ?: x.text)?.toString()?.let { SETAS.replace(it, "") }?.trim()?.takeIf { it.isNotEmpty() }?.let { partes += it }
                    return true
                }
                if (x is ViewGroup) for (i in 0 until x.childCount) if (!andar(x.getChildAt(i))) return false
                return true
            }
            if (!andar(v) || partes.isEmpty()) return null
            return partes.joinToString(", ")
        }
    }
}
