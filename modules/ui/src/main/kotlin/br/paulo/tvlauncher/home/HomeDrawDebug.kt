package br.paulo.tvlauncher.home

import android.view.View
import android.view.ViewGroup
import android.widget.TextView

/**
 * Medição da HOME (03/12/2026). Na Sala cada quadro da HOME custa ~22 ms: ~11 ms na RenderThread e ~11 ms na placa de
 * vídeo, com a thread da tela em ~2 ms. Por isso a volta à HOME e qualquer animação dela ficam acima dos 16,7 ms de um
 * quadro a 60 Hz. O código não diz qual peça pesa: na tela de Rádio (30/11) foi o número de camadas de tela cheia, e só
 * desligando uma peça por vez na TV deu para achar.
 *
 * Este comando faz o mesmo na HOME:
 * - desligar: `EXTRAS --es o home_pecas --es desligar sombra,recorte` (a HOME se refaz já sem as peças);
 * - voltar tudo: o mesmo comando com a lista vazia.
 * Fica só na memória do processo principal (a HOME roda nele): um REINICIAR também volta tudo.
 */
object HomeDrawDebug {
    /**
     * Cada peça que pode ser desligada:
     * - fundo: a foto/pintura de tela cheia;
     * - capa: a arte do item em foco;
     * - sombra: a elevation dos cards;
     * - sombra_texto: o setShadowLayer dos textos;
     * - recorte: os cantos arredondados (clipToOutline);
     * - textos: os textos;
     * - cards: tudo o que tem elevation.
     */
    val PECAS = listOf("fundo", "capa", "sombra", "sombra_texto", "recorte", "textos", "cards")

    @Volatile var desligadas: Set<String> = emptySet()
        private set

    /** A HOME aberta se refaz quando a lista muda (MainActivity põe aqui o recriar dela). */
    @Volatile var aoMudar: (() -> Unit)? = null

    /** Nomes conhecidos da lista do adb (separados por vírgula); o resto fica de fora. Puro (HomeDrawDebugTest). */
    fun ler(lista: String?): Set<String> =
        lista.orEmpty().split(',').map { it.trim().lowercase() }.filter { it in PECAS }.toSet()

    fun comando(lista: String?): String {
        desligadas = ler(lista)
        aoMudar?.invoke()
        return "desligadas=${desligadas.joinToString(",").ifEmpty { "nenhuma" }}; peças: ${PECAS.joinToString(",")}"
    }

    /**
     * Aplica nas views da HOME. É chamado a cada layout enquanto houver peça desligada, porque os cards são refeitos
     * depois. Com a lista vazia não percorre nada.
     */
    fun aplicar(raiz: View) {
        val p = desligadas
        if (p.isEmpty()) return
        percorrer(raiz) { v ->
            val nome = v.javaClass.simpleName
            if ("fundo" in p && (nome == "PhotoBackground" || nome == "WallpaperPluginView")) v.visibility = View.INVISIBLE
            if ("capa" in p && nome == "CapaFoco") v.visibility = View.INVISIBLE
            if ("cards" in p && v.elevation > 0f) v.visibility = View.INVISIBLE
            if ("sombra" in p && v.elevation != 0f) v.elevation = 0f
            if ("recorte" in p && v.clipToOutline) v.clipToOutline = false
            if (v is TextView) {
                if ("sombra_texto" in p && v.shadowRadius > 0f) v.setShadowLayer(0f, 0f, 0f, 0)
                if ("textos" in p) v.visibility = View.INVISIBLE
            }
        }
    }

    private fun percorrer(v: View, f: (View) -> Unit) {
        f(v)
        if (v is ViewGroup) for (i in 0 until v.childCount) percorrer(v.getChildAt(i), f)
    }
}
