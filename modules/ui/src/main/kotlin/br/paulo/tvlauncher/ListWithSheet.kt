package br.paulo.tvlauncher

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.AdapterView
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView

/**
 * Tela de lista com a ficha ao lado (Addons e Mídia na rede). Enxugamento da G (01/12/2026): as duas telas montavam
 * a mesma coluna (trilha, título, aviso, lista, ficha, dicas e a camada dos painéis), a mesma linha com ícone e o
 * mesmo foco em pílula, em cópias de ~40 linhas cada.
 *
 * Lista à esquerda e, quando o item tem pôster ou sinopse, a ficha à direita. [aoAbrir] = OK numa linha;
 * [aoPintar] = depois de pintar o foco (cada tela atualiza a sua ficha).
 */
class ListWithSheet(private val a: Activity, tituloTela: String, adaptador: BaseAdapter,
                    aoAbrir: (Int) -> Unit, private val aoPintar: () -> Unit) {
    val coluna = LinearLayout(a).apply {
        orientation = LinearLayout.VERTICAL
        setPaddingRelative(dp(Estilo.MARGEM_LATERAL), dp(Estilo.MARGEM_VERTICAL), dp(Estilo.MARGEM_LATERAL), dp(Estilo.MARGEM_VERTICAL))
        clipToPadding = false   // a lista entra 12 dp na margem (folga do foco); sem isso a margem cortava a pílula
    }
    val trilha: TextView = Estilo.texto(a, Estilo.Papel.SECAO).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.START; visibility = View.GONE }
    val titulo: TextView = Estilo.tituloTela(a, tituloTela).apply { setPaddingRelative(0, dp(4), 0, 0) }
    val aviso: TextView = Estilo.texto(a, Estilo.Papel.LEGENDA).apply { setPaddingRelative(0, dp(Estilo.E1), 0, dp(Estilo.E2)); textSize = 18f }
    val lista = ListView(a).apply {
        divider = null; dividerHeight = dp(6); isVerticalScrollBarEnabled = false; itemsCanFocus = false
        selector = android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)
        clipToPadding = false; setPaddingRelative(dp(18), dp(4), dp(18), dp(4))   // a linha com foco cresce 2%: folga para não cortar
        adapter = adaptador
        onItemClickListener = AdapterView.OnItemClickListener { _, _, pos, _ -> aoAbrir(pos) }
        onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) = pintarFoco()
            override fun onNothingSelected(p: AdapterView<*>?) = pintarFoco()
        }
        setOnFocusChangeListener { _, _ -> pintarFoco() }
    }
    val dicas = FrameLayout(a).apply { setPaddingRelative(0, dp(Estilo.E2), 0, 0) }
    val ficha = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE; setPaddingRelative(dp(Estilo.E2), dp(4), 0, 0) }
    val fichaCapa = ImageView(a).apply { scaleType = ImageView.ScaleType.FIT_START; adjustViewBounds = true }
    val fichaTitulo: TextView = Estilo.texto(a, Estilo.Papel.CORPO).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END; setPaddingRelative(0, dp(Estilo.E1), 0, 0) }
    val fichaTexto: TextView = Estilo.texto(a, Estilo.Papel.LEGENDA).apply { maxLines = 9; ellipsize = TextUtils.TruncateAt.END; setLineSpacing(0f, 1.2f); setPaddingRelative(0, dp(6), 0, 0) }
    /** Painéis por cima (formulários, busca, confirmação), com o fundo escurecido. */
    val camada = FrameLayout(a).apply { visibility = View.GONE; setBackgroundColor(0xB3000000.toInt()); isClickable = true }

    init {
        coluna.addView(trilha); coluna.addView(titulo); coluna.addView(aviso)
        ficha.addView(fichaCapa, LinearLayout.LayoutParams(dp(200), dp(300)))
        ficha.addView(fichaTitulo); ficha.addView(fichaTexto)
        val miolo = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
        miolo.addView(lista, LinearLayout.LayoutParams(0, -1, 1f).apply { marginStart = -dp(12); marginEnd = -dp(12) })
        miolo.addView(ficha, LinearLayout.LayoutParams(dp(360), -1).apply { marginStart = dp(Estilo.E2) })
        coluna.addView(miolo, LinearLayout.LayoutParams(-1, 0, 1f)); coluna.addView(dicas)
    }

    /** Põe a tela na janela: coluna, [meio] (ex.: a foto em tela cheia) e a camada por cima de tudo. */
    fun montar(meio: View? = null) {
        val raiz = FrameLayout(a).apply { background = Estilo.fundoTela(a) }
        raiz.addView(coluna, FrameLayout.LayoutParams(-1, -1))
        meio?.let { raiz.addView(it, FrameLayout.LayoutParams(-1, -1)) }
        raiz.addView(camada, FrameLayout.LayoutParams(-1, -1))
        a.setContentView(raiz)
        // Com o teclado aberto, a janela encolhia e cortava o painel (botões pela metade, visto na TV): empurra em vez de encolher.
        a.window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN)
        Estilo.entrar(coluna)
    }

    /** Título, trilha ("Início  ›  Pasta") e aviso do nível que está na tela. */
    fun cabecalho(nome: String, antes: List<String>, texto: String) {
        titulo.text = nome
        trilha.text = antes.joinToString("  ›  ")
        trilha.visibility = if (antes.isNotEmpty()) View.VISIBLE else View.GONE
        aviso.text = texto
    }

    /** Troca as dicas de teclas e devolve o foco à lista (se nenhum painel estiver aberto). */
    fun terminar(barra: View) {
        dicas.removeAllViews(); dicas.addView(barra)
        if (camada.visibility != View.VISIBLE) lista.requestFocus()
        lista.post { pintarFoco() }
    }

    fun fecharPainel() {
        camada.visibility = View.GONE; camada.removeAllViews()
        lista.requestFocus()
    }

    /** A linha selecionada com a lista focada vira pílula branca (Estilo.focarLinha); as outras voltam ao normal. */
    fun pintarFoco() {
        val sel = lista.selectedItemPosition
        for (i in 0 until lista.childCount) {
            val v = lista.getChildAt(i)
            val pos = lista.firstVisiblePosition + i
            if (v is LinearLayout && v.tag == TAG_LINHA) focar(v, lista.hasFocus() && pos == sel)
        }
        aoPintar()
    }

    fun focar(v: LinearLayout, foco: Boolean) {
        Estilo.focarLinha(v, foco)
        (v.getChildAt(0) as? ImageView)?.let { if (foco) it.setColorFilter(Estilo.TEXTO_NO_FOCO) else it.clearColorFilter() }
        v.animate().scaleX(if (foco) Estilo.ESCALA_LINHA else 1f).scaleY(if (foco) Estilo.ESCALA_LINHA else 1f).setDuration(Estilo.FOCO_MS).start()
    }

    /**
     * Nome da linha para o leitor de tela e o MCP (Revisão, item 434 do checklist, 03/12/2026: as linhas da Rede não
     * tinham nome): título, subtítulo e valor visíveis, nessa ordem. Chamar depois de preencher os textos.
     */
    fun nomear(v: LinearLayout) {
        val textos = v.getChildAt(1) as? LinearLayout
        val partes = listOfNotNull(textos?.getChildAt(0), textos?.getChildAt(1), v.getChildAt(2))
            .mapNotNull { (it as? TextView)?.takeIf { t -> t.visibility == View.VISIBLE }?.text?.toString()?.removeSuffix("›")?.trim() }
            .filter { it.isNotEmpty() }
        v.contentDescription = partes.joinToString(", ").ifEmpty { null }
    }

    /** Linha da lista: ícone, título + subtítulo e, com [comValor], um valor à direita ("Ligado  ›"). */
    fun novaLinha(ctx: Context, comValor: Boolean = false): LinearLayout = LinearLayout(ctx).apply {
        tag = TAG_LINHA
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(56)
        setPaddingRelative(dp(Estilo.E2 + 4), dp(10), dp(Estilo.E2 + 4), dp(10))
        addView(ImageView(ctx), LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(Estilo.E2) })
        addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            addView(Estilo.texto(ctx, Estilo.Papel.CORPO).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
            addView(Estilo.texto(ctx, Estilo.Papel.LEGENDA).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setPaddingRelative(0, dp(3), 0, 0) })
        }, LinearLayout.LayoutParams(0, -2, 1f))
        if (comValor) addView(Estilo.texto(ctx, Estilo.Papel.CORPO), LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(Estilo.E2) })
        background = Estilo.superficie(ctx, false)
    }

    private fun dp(v: Int) = Estilo.dp(a, v)

    private companion object { const val TAG_LINHA = "linha" }
}
