package br.paulo.tvlauncher.home

import android.content.Context
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.ImageView
import br.paulo.tvlauncher.DesignTokens
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.player.PlayerDrawDebug

/**
 * Pôster de card das grades (Filmes, Séries), com cantos arredondados (13/11/2026).
 *
 * Antes era um ImageView com fundo cinza arredondado SEMPRE: com o pôster carregado, a GPU pintava o cinza e o pôster
 * por cima, em cada card, a cada quadro da rolagem (sobreposição medida na Sala). Agora o cinza só existe enquanto o
 * pôster não chega. O arredondado do recorte vem de um contorno próprio (antes vinha do fundo, que agora some).
 *
 * Sem novo layout quando a imagem chega (13/11/2026, rodada 4): o ImageView pede um layout a cada imagem trocada (o
 * tamanho dela muda de "nenhum" para o do pôster), e o cinza de espera, quando era o fundo, pedia outro ao entrar e
 * sair. Cada pedido subia até a raiz e refazia a grade inteira no quadro seguinte, uma vez por pôster que chegava. O
 * card tem tamanho fixo (a coluna da grade x a altura do pôster) e o CENTER_CROP se ajusta sozinho ao tamanho da View,
 * então a imagem nova só precisa ser redesenhada.
 *
 * Cantos sem recorte (10/12/2026): o arredondado vinha de clipToOutline, um recorte por card a cada quadro. Medido na Sala
 * (v494255, Séries): era o maior gasto da rolagem, "Slow issue draw commands" 24-31 com ele e 6-7 sem ele, p50 16 -> 11 ms.
 * Agora o pôster é pintado como um retângulo arredondado com um pincel feito da própria foto (BitmapShader), na mesma
 * posição que o CENTER_CROP daria: um único desenho, sem recorte, e a mesma cara. `EXTRAS --es o player_pecas --es reduzir
 * capa_recorte_antigo` volta ao recorte para comparar.
 */
class CapaCartao(ctx: Context, val raioPx: Float) : ImageView(ctx) {
    // Pode ser lido antes do init (se o construtor do ImageView chamar setImageDrawable): por isso é anulável.
    private var espera: GradientDrawable? = GradientDrawable().apply { cornerRadius = raioPx; setColor(Estilo.BORDA) }

    /**
     * Avisa quando o card ganha ou perde o pôster (19/11/2026): o nome do filme só aparece sobre o cinza de espera ou
     * quando o pôster não existe. Quem usa troca INVISIBLE/VISIBLE (sem GONE), que não pede layout.
     */
    var aoTrocar: ((temImagem: Boolean) -> Unit)? = null

    // true só enquanto troca a imagem de um card que já tem tamanho: aí o pedido de layout do ImageView é ignorado.
    private var semLayout = false

    init {
        scaleType = ScaleType.CENTER_CROP
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, o: Outline) { o.setRoundRect(0, 0, v.width, v.height, raioPx) }
        }
        // A/B da rolagem (PlayerDrawDebug): só o recorte antigo usa o contorno; o padrão arredonda no próprio desenho.
        clipToOutline = recorteAntigo && !semCantos
    }

    // Lidos na hora: o :player relê o arquivo do A/B ao abrir a tela, antes dos cards nascerem.
    private val semCantos get() = PlayerDrawDebug.tem(PlayerDrawDebug.CAPA_SEM_RECORTE)
    private val recorteAntigo get() = PlayerDrawDebug.tem(PlayerDrawDebug.CAPA_RECORTE_ANTIGO)
    private val assada get() = PlayerDrawDebug.tem(PlayerDrawDebug.CAPA_ASSADA)

    // Pinta a foto arredondada onde o CENTER_CROP a poria (PincelArredondado, também usado em "Todos os apps").
    private val pincel = PincelArredondado()

    // setImageBitmap e setImageResource passam por aqui. O ImageView já chama invalidate(): o quadro seguinte redesenha.
    override fun setImageDrawable(d: Drawable?) {
        semLayout = width > 0 && height > 0
        try { super.setImageDrawable(d) } finally { semLayout = false }
        aoTrocar?.invoke(d != null)
    }

    override fun requestLayout() {
        if (!semLayout) super.requestLayout()
    }

    /**
     * Capa gerada (estudo global 20/11/2026, ideia 8). Por quê: título sem pôster virava um retângulo cinza (visto na Sala,
     * em Desenhos). Para quê: a grade continua bonita e se lê pelo nome, que já aparece por cima. Como: um degradê do grafite
     * com um toque de laranja (o tom vem do título, então o mesmo título é sempre igual; 27/11/2026: só a paleta) para a Noite.
     * Quem usa passa o título em [semente]; sem semente, fica o cinza de espera de antes.
     */
    var semente: String? = null
        set(v) { if (field != v) { field = v; gerada = null; invalidate() } }
    private var gerada: GradientDrawable? = null

    // O cinza de espera é desenhado aqui (e não como fundo) para trocar de estado sem pedir layout.
    override fun onDraw(c: Canvas) {
        val atual = drawable
        if (atual != null) {
            // Recorte antigo ligado ou sem cantos (A/B): o desenho normal do ImageView. Algo que não é foto também.
            // capa_assada: o pôster já veio assado no tamanho do card (PlayerLogos, fila de fundo), com os cantos
            // transparentes: o desenho normal do ImageView é uma cópia 1:1, sem pincel nem recorte.
            if (clipToOutline || semCantos || (assada && jaAssada(atual)) || !pincel.desenhar(this, c, raioPx)) super.onDraw(c)
            return
        }
        val s = semente
        val d = if (s.isNullOrBlank()) espera else gerada ?: GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(corDe(s), DesignTokens.NIGHT)).apply { cornerRadius = raioPx }.also { gerada = it }
        d?.let { it.setBounds(0, 0, width, height); it.draw(c) }
    }

    private fun jaAssada(d: Drawable): Boolean {
        val b = (d as? android.graphics.drawable.BitmapDrawable)?.bitmap ?: return false
        return b.width == width && b.height == height
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) ultimoTamanho = w to h
    }

    companion object {
        /**
         * Tamanho do último card medido (todos os pôsteres de uma grade têm o mesmo). Para assar a capa de um card que
         * ainda não passou pelo layout (1º preenchimento da grade); se não bater, o card desenha com o pincel.
         */
        @Volatile var ultimoTamanho: Pair<Int, Int>? = null

        /** Tamanho para assar a capa de [v]: o dele, ou o do último card medido. */
        fun tamanhoParaAssar(v: CapaCartao): Pair<Int, Int>? =
            if (v.width > 0 && v.height > 0) v.width to v.height else ultimoTamanho

        /** A cor do título: grafite com um toque de laranja, sempre a mesma para o mesmo nome ([Estilo.corCapa]). */
        fun corDe(titulo: String): Int = Estilo.corCapa(titulo)
    }
}
