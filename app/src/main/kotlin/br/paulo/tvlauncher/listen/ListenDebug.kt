package br.paulo.tvlauncher.listen

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import java.io.File

/**
 * Medição das telas de entrada (Rádio, Podcasts, Jogos), 30/11/2026, #714: na Sala elas gastam ~30 ms de placa de vídeo
 * por quadro contra <10 ms da HOME, com poucas operações de desenho; o #727 tirou camadas e não mudou nada. Este
 * comando desliga peças da [CruzOuvir] uma por vez para achar a cara: `EXTRAS --es o ouvir_pecas --es desligar sombra,veu`
 * (vazio = tudo de volta) e reabrir a tela. Só para medir, nada fica salvo além do arquivo de uma linha.
 *
 * Arquivo, não memória: a Rádio e os Podcasts rodam no processo :player e o comando chega no processo principal.
 */
object ListenDebug {
    val PECAS = listOf("fundo", "veu", "arte", "sombra", "texto", "capas", "icones")
    private const val ARQUIVO = "listen-debug.txt"

    /** Nomes conhecidos da lista do adb (separados por vírgula); o resto fica de fora. Puro (ListenDebugTest). */
    fun ler(lista: String?): Set<String> =
        lista.orEmpty().split(',').map { it.trim().lowercase() }.filter { it in PECAS }.toSet()

    /** Grava a lista para a próxima tela aberta e diz o que ficou desligado. */
    fun comando(ctx: Context, lista: String?): String {
        val pecas = ler(lista)
        val f = File(ctx.filesDir, ARQUIVO)
        if (pecas.isEmpty()) f.delete() else f.writeText(pecas.joinToString(","))
        return "desligadas=${pecas.joinToString(",").ifEmpty { "nenhuma" }} (reabra a tela); peças: ${PECAS.joinToString(",")}"
    }

    /** O que está desligado agora (lido ao montar a tela; sem arquivo = nada). */
    fun desligadas(ctx: Context): Set<String> =
        runCatching { File(ctx.filesDir, ARQUIVO).takeIf { it.exists() }?.readText() }.getOrNull()?.let { ler(it) } ?: emptySet()

    /** Aplica nas views da tela: chamado a cada layout enquanto houver peça desligada (os itens entram depois). */
    fun aplicar(raiz: ViewGroup, pecas: Set<String>, arte: View, veu: View) {
        if ("fundo" in pecas) (raiz.parent as? View)?.takeIf { it.background !is android.graphics.drawable.ColorDrawable }?.setBackgroundColor(br.paulo.tvlauncher.DesignTokens.NIGHT)
        if ("veu" in pecas) veu.visibility = View.GONE
        if ("arte" in pecas) arte.visibility = View.GONE
        percorrer(raiz) { v ->
            when (v) {
                is CapaOuvir -> {
                    if ("capas" in pecas) v.visibility = View.INVISIBLE
                    // Some a peça inteira (como no ImageView abaixo): tirar só o ícone fazia a capa desenhar o quadro
                    // arredondado e as iniciais no lugar, trocando um custo por outro e enganando a medição.
                    if ("icones" in pecas && v.icone is IconeOuvir) v.visibility = View.INVISIBLE
                }
                is TextView -> {
                    if ("sombra" in pecas && v.shadowRadius > 0f) v.setShadowLayer(0f, 0f, 0f, 0)
                    if ("texto" in pecas) v.visibility = View.INVISIBLE
                }
                is ImageView -> if ("icones" in pecas && v.drawable is IconeOuvir) v.visibility = View.INVISIBLE
            }
        }
    }

    private fun percorrer(v: View, f: (View) -> Unit) {
        f(v)
        if (v is ViewGroup) for (i in 0 until v.childCount) percorrer(v.getChildAt(i), f)
    }
}
