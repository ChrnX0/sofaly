package br.paulo.tvlauncher

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import br.paulo.tvlauncher.resources.R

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
    val camada: FrameLayout = object : FrameLayout(a) {
        // Com um painel aberto o D-pad não pode escapar para a coluna escurecida atrás dele (foco "perdido" na lista,
        // que o painel cobre): enquanto a camada aparece, a coluna não oferece foco; ao fechar, volta ao normal.
        // (setVisibility, não onVisibilityChanged: este só dispara com a view já na janela.)
        override fun setVisibility(visibility: Int) {
            super.setVisibility(visibility)
            coluna.descendantFocusability =
                if (visibility == View.VISIBLE) ViewGroup.FOCUS_BLOCK_DESCENDANTS else ViewGroup.FOCUS_BEFORE_DESCENDANTS
        }
    }.apply { visibility = View.GONE; setBackgroundColor(0xB3000000.toInt()); isClickable = true }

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
        // O nome do nó vem no [preencher], e não por Estilo.nomePelosTextos: a linha mora numa ListView.
    }

    /**
     * Preenche uma linha de [novaLinha] para o item da vez (o getView dos Addons e da Mídia na rede): ícone, título,
     * explicação (some quando vazia), valor à direita ("Ligado  ›", só na linha com valor) e o foco.
     *
     * E o nome do nó da linha (título, explicação, valor), escrito aqui a cada uso: o TalkBack e a automação liam a
     * linha vazia (Plex, Jellyfin, Emby, pendrive; árvore de acessibilidade da Sala, 03/12/2026). Não pode ser delegate:
     * a cada notifyDataSetChanged (todo desenhar() das duas telas) e a cada rolagem a linha passa pela pilha de sobras
     * da ListView, e o RecycleBin do AbsListView troca o delegate por null (clearScrapForRebind); a mesma lição do #1187
     * no PlayerListaTela. AccessibleNamesTest.linhaDaListaComFichaTemNomeDepoisDeRepintarERolar prova com a lista real.
     */
    fun preencher(linha: LinearLayout, icone: Drawable, titulo: CharSequence, sub: CharSequence?, valor: CharSequence? = null, foco: Boolean) {
        val textos = linha.getChildAt(1) as LinearLayout
        val t = textos.getChildAt(0) as TextView
        val s = textos.getChildAt(1) as TextView
        val v = linha.getChildAt(2) as? TextView
        // Cor normal guardada de novo a cada uso: a linha reciclada pode ter vindo com a cor do foco.
        for ((tv, cor) in listOfNotNull(t to Estilo.TEXTO, s to Estilo.TEXTO_2, v?.let { it to Estilo.TEXTO_2 })) {
            tv.setTag(R.id.estilo_cor_normal, cor); tv.setTextColor(cor)
        }
        (linha.getChildAt(0) as ImageView).setImageDrawable(icone)
        t.text = titulo
        s.text = sub ?: ""; s.visibility = if (sub.isNullOrEmpty()) View.GONE else View.VISIBLE
        if (v != null) { v.text = valor?.let { "$it  ›" } ?: ""; v.visibility = if (valor == null) View.GONE else View.VISIBLE }
        focar(linha, foco)
        linha.contentDescription = Estilo.textosAVista(linha)
    }

    private fun dp(v: Int) = Estilo.dp(a, v)

    private companion object { const val TAG_LINHA = "linha" }
}
