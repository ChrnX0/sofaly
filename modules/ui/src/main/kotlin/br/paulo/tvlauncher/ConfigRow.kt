package br.paulo.tvlauncher

import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.settings.mostrarDica

// Fase 5 da G (09/12/2026): a linha das Configurações saiu de ConfigLauncherActivity.kt. O nome da classe fica LinhaCfg
// (os testes de tela procuram a linha por javaClass.simpleName).

private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

/**
 * A linha das Configurações: [título / detalhe] à esquerda e um acessório à direita (chave, valor ou seta).
 * Fica clara e cresce um pouco com o foco, como as linhas do popup e da tela de DNS.
 */
internal class LinhaCfg(private val tela: ConfigLauncherActivity, focavel: Boolean) : LinearLayout(tela) {
    // 2 linhas: título longo ("Travar Forçar parada…") cortava no meio (teste 100%, 23/11/2026)
    private val tTitulo = Estilo.texto(tela, Estilo.Papel.CORPO).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END }
    // Sem "…" (passada da Sala 27/11: "A tel…", "O PIN d…" e "O…" escondiam o fim da explicação em 3 abas): a
    // explicação quebra quantas linhas precisar, como o valor do quadro da conta (regra de 24/11).
    private val tDetalhe = Estilo.texto(tela, Estilo.Papel.LEGENDA).apply {
        setPaddingRelative(0, tela.dp(4), 0, 0)
    }
    private var tSeta: TextView? = null
    private var focada = false
    private var ligadoAgora: Boolean? = null
    /** O nome da linha (a tela de grupos classifica a linha por ele) e o estado da chave, se ela tiver uma. */
    val tituloTexto: String get() = tTitulo.text.toString()
    val estaLigado: Boolean? get() = ligadoAgora
    /** Chamado depois que a chave desta linha muda de estado: o cabeçalho que conta "N de M ligados" se repinta por aqui. */
    var aoMudarChave: (() -> Unit)? = null
    /**
     * Linha que abre/recolhe um grupo (cabeçalho dos cartões): true = aberta, false = recolhida, null = não é desse tipo.
     * O leitor de tela fala o estado pela ação EXPAND/COLLAPSE (o sistema traduz "expandido/recolhido"); os glifos ▴▾ do
     * texto só desenham e não são lidos (Revisão 16/12/2026: o leitor dizia o nome do triângulo e nunca o estado).
     */
    var expandido: Boolean? = null
    private val direita = FrameLayout(tela)
    private var trilho: View? = null
    private var bolinha: View? = null
    private var tValor: TextView? = null
    /** Guiado: o valor escolhido na 2ª linha, embaixo do nome ("Escuro", "5 min"), como no Projectivy. */
    private val tValorBaixo = Estilo.texto(tela, Estilo.Papel.CORPO).apply {
        // 2 linhas (02/12/2026): em russo o modo "Для близкого, о котором я забочусь" saía "о …ром я забочусь"
        // (teste de submenus medidos). O meio cortado só ajuda em nome de arquivo, que em 2 linhas cabe inteiro.
        maxLines = 2; ellipsize = TextUtils.TruncateAt.END; visibility = View.GONE; setPaddingRelative(0, tela.dp(2), 0, 0)
    }
    override fun onInitializeAccessibilityNodeInfo(info: android.view.accessibility.AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        when (expandido) {
            true -> info.addAction(android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.ACTION_COLLAPSE)
            false -> info.addAction(android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.ACTION_EXPAND)
            null -> {}
        }
    }

    /** ◀ numa linha de valor: volta um passo (quem monta a linha diz como; sem isto, ◀ não muda nada). */
    var anterior: (() -> Unit)? = null
    /** O nome com que o UsoLocal conta esta linha ("opcao:<título>"); o modo Simples mostra as mais usadas. */
    var chaveUso: String? = null

    /**
     * Painel ao lado: ◀▶ mudam a linha sem entrar nela. Chave: ▶ liga, ◀ desliga. Valor: ▶ = próximo (o mesmo do OK),
     * ◀ = [anterior]. Devolve se mudou algo.
     */
    fun mudaComSeta(direita: Boolean): Boolean {
        val lig = ligadoAgora
        return when {
            lig != null -> if (lig != direita) { performClick(); true } else false
            tValor != null -> if (direita) { performClick(); true } else anterior?.let { it(); true } ?: false
            else -> false
        }
    }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPaddingRelative(tela.dp(Estilo.E3), tela.dp(14), tela.dp(Estilo.E3), tela.dp(14))
        val textos = LinearLayout(tela).apply { orientation = VERTICAL; addView(tTitulo); addView(tValorBaixo); addView(tDetalhe) }
        addView(textos, LayoutParams(0, WRAP, 1f))
        addView(direita, LayoutParams(WRAP, WRAP).apply { marginStart = tela.dp(16) })
        if (focavel) {
            isFocusable = true
            isClickable = true
            background = tela.vidro(false)
            setOnFocusChangeListener { v, temFoco ->
                focada = temFoco
                v.background = tela.vidro(temFoco)
                pintarTextos()
                // Guiado: a pílula não cresce (no Projectivy só a faixa clara aparece; a linha fica parada no lugar).
                val escala = if (temFoco && !tela.linhaGuiada) Estilo.ESCALA_LINHA else 1f
                v.animate().scaleX(escala).scaleY(escala).setDuration(Estilo.FOCO_MS).start()
                if (temFoco) tela.mostrarDica(noMenu = false)
            }
            // Linha de valor ("Protetor de tela, 5 min") lida pelo nome (Revisão na Sala, 03/12/2026: vinha sem texto).
            // A linha com chave já escreve "<título>: ligado" no contentDescription, e o delegate respeita.
            Estilo.nomePelosTextos(this)
        }
    }

    // 3 linhas: com a letra maior (18/11/2026) a explicação não pode cortar
    fun montarLinha(titulo: String, detalhe: String, maxLinhas: Int = Int.MAX_VALUE) {
        tTitulo.text = titulo
        tDetalhe.text = detalhe
        tDetalhe.maxLines = maxLinhas
        tDetalhe.visibility = if (detalhe.isEmpty()) View.GONE else View.VISIBLE
    }

    fun detalhe(novo: String) = montarLinha(tTitulo.text.toString(), novo, tDetalhe.maxLines)

    /** Foco = linha branca: os textos escurecem (o valor também; laranja ficou só para marca, foco e progresso). */
    private fun pintarTextos() {
        // Só o Quadro (fundo branco) escurece o texto. Vale também no guiado (28/11/2026, Sala v477422: no Vidro
        // colorido, que vem de fábrica com o Quadro, a linha focada do guiado ficava branca com o texto creme).
        val escura = focada && Estilo.focoEscurece(context)
        tValorBaixo.setTextColor(when { escura -> Estilo.ACENTO_NO_FOCO; tela.linhaGuiada -> Estilo.ACENTO; else -> Estilo.TEXTO_2 })
        tTitulo.setTextColor(if (escura) Estilo.TEXTO_NO_FOCO else Estilo.TEXTO)
        tDetalhe.setTextColor(if (escura) Estilo.TEXTO_NO_FOCO_2 else Estilo.TEXTO_2)
        tValor?.setTextColor(if (escura) Estilo.TEXTO_NO_FOCO_2 else Estilo.TEXTO_2)   // valor sem laranja (crítica de design 19/11/2026)
        tSeta?.setTextColor(if (escura) Estilo.TEXTO_NO_FOCO_2 else Estilo.TEXTO_3)
        ligadoAgora?.let { pintarChave(it) }
    }

    /** Mostra a chave de liga/desliga no estado [sim]. */
    fun ligado(sim: Boolean) {
        if (trilho == null) {
            direita.removeAllViews()
            trilho = View(context)
            bolinha = View(context)
            direita.addView(trilho, FrameLayout.LayoutParams(tela.dp(50), tela.dp(28), Gravity.CENTER_VERTICAL))
            direita.addView(bolinha, FrameLayout.LayoutParams(tela.dp(22), tela.dp(22), Gravity.CENTER_VERTICAL))
        }
        ligadoAgora = sim
        pintarChave(sim)
        (bolinha!!.layoutParams as FrameLayout.LayoutParams).apply {
            gravity = Gravity.CENTER_VERTICAL or if (sim) Gravity.END else Gravity.START
            marginStart = if (sim) 0 else tela.dp(3); marginEnd = if (sim) tela.dp(3) else 0
        }
        bolinha!!.requestLayout()
        contentDescription = "${tTitulo.text}: ${if (sim) tela.getString(R.string.cl_ligado) else tela.getString(R.string.cl_desligado)}"
        aoMudarChave?.invoke()
    }

    /** Interruptor: ligado = acento (no foco, acento escuro); desligado = trilho apagado. */
    private fun pintarChave(sim: Boolean) {
        val focada = focada && Estilo.focoEscurece(context)   // no Fio e no Véu a chave fica como está
        trilho?.background = Estilo.fundo(context,
            when { sim && focada -> Estilo.ACENTO_NO_FOCO; sim -> Estilo.ACENTO; focada -> 0x33121212; else -> 0x33FFFFFF },
            Estilo.RAIO)
        bolinha?.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (sim) (if (focada) Estilo.FOCO else Estilo.FUNDO) else (if (focada) Estilo.TEXTO_NO_FOCO else Estilo.TEXTO))
        }
    }

    /** Mostra o valor atual à direita (ex.: "5 min", "Escuro"). */
    fun valor(v: String) {
        // Uma linha só e largura com teto: um valor longo (ex.: nome de arquivo do "Meu fundo") espremia o título
        // em "Meu…" (visto na Sala, 17/11/2026). MIDDLE guarda o começo, a extensão e o "›".
        val t = tValor ?: Estilo.texto(context, Estilo.Papel.CORPO).apply {
            setSingleLine(true); ellipsize = TextUtils.TruncateAt.MIDDLE; maxWidth = tela.dp(if (tela.painel) 220 else 360)
        }.also {
            direita.removeAllViews()
            // WRAP explícito: o padrão do FrameLayout é MATCH_PARENT, e aí o TextView refaz o texto novo na largura
            // do ANTERIOR sem pedir layout ("Duotom" -> "Nen…m", visto na Sala, 18/11/2026).
            direita.addView(it, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER_VERTICAL or Gravity.END))
            tValor = it
        }
        if (tela.linhaGuiada) {   // ▾ = abre uma lista de opções; o valor desce para baixo do nome
            tValorBaixo.text = v; tValorBaixo.visibility = View.VISIBLE
            t.text = "▾"
        } else t.text = "$v  ›"
        pintarTextos()
    }

    fun seta() {
        direita.removeAllViews()
        // A mesma seta do valor ("Escuro  ›"): antes era uma seta fina no tamanho de título, de outro desenho.
        // Guiado: ▸ = abre outra página (o sinal do Projectivy); nos outros jeitos, a seta fina de sempre.
        direita.addView(Estilo.texto(context, Estilo.Papel.CORPO, if (tela.linhaGuiada) "▸" else "›").also { tSeta = it })
        pintarTextos()
    }
}
