package br.paulo.tvlauncher.home

import br.paulo.tvlauncher.mostrarChance
import android.text.TextUtils
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.MainActivity
import br.paulo.tvlauncher.home.HomeConstants.ALTURA_TOPO
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.screensaver.RelogioTela

private const val WRAP = android.view.ViewGroup.LayoutParams.WRAP_CONTENT

/**
 * As asas da Ilha (barra única): montar as duas caixas, deixar só os ícones, o espaço do texto do foco e o deslize ao
 * abrir. Saiu de HomeIsland.kt em 08/12/2026 sem mudar nada. As peças pequenas (o que o leitor diz, o texto do foco,
 * esconder textos, compactar, a cor do ícone e o glifo do câmbio) moram em HomeIslandWingParts.kt desde 14/12/2026.
 */

/**
 * Ilha com asas (barra única; Paulo escolheu a opção C em 30/11/2026, maquete https://claude.ai/artifact/TZSgB9oBjxPUPZ68iQc5mB).
 * A ilha fica no centro e não sai dali. A faixa de cima vira duas asas, cada uma numa caixa cheia sem contorno (a das
 * Configurações): à esquerda perfil, busca e voz; à direita câmbio, clima e data (o clima mudou de asa em 01/12/2026). A hora sai da asa (a ilha já mostra).
 * Ao abrir e fechar, as asas deslizam de trás da ilha para os lados ([asaDeslize]).
 */
internal fun MainActivity.montarAsas(topo: ViewGroup, pilula: View) {
    val esquerda = topo.getChildAt(1) as? ViewGroup ?: return
    val direita = topo.getChildAt(2) as? LinearLayout ?: return
    // Os itens vivos (tocando, despertador, timer, avisos) saem da asa e vão para a gaveta da ilha, com o texto inteiro.
    montarGaveta(pilula)
    // As cápsulas de dentro perdem o fundo próprio: a asa inteira é uma caixa só.
    for (i in 0 until esquerda.childCount) esquerda.getChildAt(i).background = null
    esquerda.background = Estilo.caixa(this, ALTURA_TOPO / 2)
    esquerda.setPaddingRelative(dp(6), 0, dp(6), 0)
    // A hora já está na ilha: a asa da direita fica com a cotação (que sai da cápsula do clima) e a data.
    direita.getChildAt(0)?.visibility = View.GONE
    (pilulas.cotacao.parent as? ViewGroup)?.removeView(pilulas.cotacao)
    direita.addView(pilulas.cotacao, 0, LinearLayout.LayoutParams(WRAP, dp(ALTURA_TOPO - 16)))
    // O clima vai para a direita, junto da cotação e da data (Paulo, 01/12/2026): a esquerda fica só com perfil, busca e voz.
    // O bloco do clima sai da cápsula de origem (que some, vazia) e entra depois da cotação, com os mesmos textos e cliques.
    (climaViews.txtTemp.parent as? ViewGroup)?.let { bloco ->
        val origem = bloco.parent as? ViewGroup
        origem?.removeView(bloco)
        origem?.visibility = View.GONE
        direita.addView(bloco, direita.indexOfChild(pilulas.cotacao) + 1, LinearLayout.LayoutParams(WRAP, dp(ALTURA_TOPO - 16)).apply { marginStart = dp(2) })
    }
    direita.background = Estilo.caixa(this, ALTURA_TOPO / 2)
    direita.setPaddingRelative(dp(6), 0, dp(10), 0)
    (direita.layoutParams as? FrameLayout.LayoutParams)?.let { it.marginEnd = dp(Grade.MARGEM); it.height = dp(ALTURA_TOPO); direita.layoutParams = it }
    // A ilha cresce e encolhe com o evento: a asa da esquerda refaz a conta do espaço que sobra até ela.
    pilula.addOnLayoutChangeListener { _, l, _, r, _, ol, _, or_, _ -> if (r - l != or_ - ol) esquerda.requestLayout() }
    asasSoIcones(esquerda, direita)
    // O detalhe do item em foco vai para a Ilha; o evento da vez volta quando o foco sai da faixa de cima.
    ouvintesJanela.focus { _, novo ->
        val naGaveta = novo != null && naGaveta(novo)
        val naFaixa = naGaveta || (novo != null && novo !== topo && generateSequence(novo.parent) { it.parent }.any { it === topo })
        val texto = if (naFaixa && !naGaveta) detalheDoFoco(novo!!) else ""
        val fio = ilha.focoFio ?: return@focus
        val txt = ilha.focoTexto ?: return@focus
        // Sem espaço dos dois lados (asa da esquerda cheia: alarme, timer, chuva): o texto do foco não aparece, a ilha
        // fica só com a hora, no centro, sem cobrir a asa (Revisão, 01/12/2026).
        val largura = if (texto.isNotEmpty()) larguraDoFoco(pilula, esquerda, direita, txt) else 0
        val mostrar = texto.isNotEmpty() && largura > 0
        if (txt.text.toString() == texto && (txt.visibility == View.VISIBLE) == mostrar) return@focus
        if (capaPronta && !semAnimacoes()) (pilula.parent as? ViewGroup)?.let { transicaoNaIlha(it, android.transition.ChangeBounds()) }
        // A ilha não pode passar por cima das asas (Sala v480203: "Chuva 53% em 7 h" cobria o "53%" da asa do clima).
        // Ela fica SEMPRE no centro da tela (Paulo, 01/12/2026; antes ia para o centro do vão e andava ~150 px para a
        // direita): o texto usa o espaço simétrico até a asa mais perto e o que não couber rola (marquee).
        if (mostrar) txt.maxWidth = largura
        val desvio = 0f
        if (mostrar) { txt.ellipsize = TextUtils.TruncateAt.MARQUEE; txt.marqueeRepeatLimit = -1 }
        if (pilula.translationX != desvio) {
            if (capaPronta && !semAnimacoes()) pilula.animate().translationX(desvio)
                .setDuration(br.paulo.tvlauncher.DesignTokens.MS_FAST).setInterpolator(Estilo.curva()).start()
            else pilula.translationX = desvio
        }
        txt.text = texto
        txt.isSelected = mostrar
        txt.visibility = if (mostrar) View.VISIBLE else View.GONE
        fio.visibility = txt.visibility
        ilha.naFaixa = naFaixa
        mostrarGrupoDoEvento()
        refazerIlhaDepois(pilula)
    }
}

/**
 * Asas só com ícones (Paulo escolheu a ideia 2 em 30/11/2026, prévia https://claude.ai/artifact/3qrNrPcw8bGPnirUcqeA7T):
 * cada item da faixa de cima fica com o ícone (e um número curto: 21°, o dia); o texto longo sai da asa e aparece na
 * Ilha quando o item ganha o foco ([detalheDoFoco]). Os textos continuam sendo preenchidos (só ficam escondidos): a Ilha
 * e o leitor de tela leem deles.
 */
private fun MainActivity.asasSoIcones(esquerda: ViewGroup, direita: LinearLayout) {
    // Clima: fica o ícone, a temperatura e, com chuva prevista, guarda-chuva + "65%" (Paulo, 30/11/2026); a frase
    // inteira ("Chuva 65% em 13 h") vai para a Ilha.
    climaEstado.chuvaSoCurta = true
    mostrarChance(climaEstado.ultimaChance)
    (climaViews.txtChuva.parent as? ViewGroup)?.contentDescription = null
    // Tocando agora e avisos (despertador, timer): fica a capa/ícone; o título vai para a Ilha.
    // A cápsula do clima fica como está (o ícone dele pode ser um texto: txtIcone).
    val clima = generateSequence(climaViews.txtTemp as View) { it.parent as? View }.firstOrNull { it.parent === esquerda }
    for (i in 0 until esquerda.childCount) (esquerda.getChildAt(i) as? ViewGroup)?.takeIf { it !== clima }?.let { esconderTextos(it); compactarSoIcone(it) }
    // Cotação: o ícone do câmbio no lugar de "US$ 5,65 · € 6,20".
    pilulas.txtCotacao.visibility = View.GONE
    pilulas.cotacao.addView(ImageView(this).apply {
        setImageDrawable(CambioGlyph(corDoIconeDaAsa("cambio")))
        setTag(R.id.tingir_no_foco, true)   // no foco a moeda escurece como os outros ícones (era cinza sobre branco)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }, 0, LinearLayout.LayoutParams(dp(22), dp(22)))
    // O leitor diz o valor (dólar, euro...) como faz com o clima e a data, não só o rótulo (#1601).
    falaNaHora(pilulas.cotacao) {
        pilulas.txtCotacao.text?.toString().orEmpty().trim().let { v ->
            if (v.isEmpty()) getString(R.string.hc_cotacao_rotulo) else "${getString(R.string.hc_cotacao_rotulo)}: $v"
        }
    }
    // Data: o calendário com o número do dia; a data inteira vai para a Ilha.
    (direita.getChildAt(direita.childCount - 1) as? LinearLayout)?.let { data ->
        data.getChildAt(0)?.visibility = View.GONE
        data.addView(ImageView(this).apply {
            setImageDrawable(IconeLinha(IconeLinha.Tipo.CALENDARIO))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(8) })
        data.addView(RelogioTela(this, data = true).apply {
            format12Hour = "d"; format24Hour = "d"
            textSize = Estilo.Leitura.DICA   // em sp, o papel de leitura do sistema
            setTextColor(textoClaro); typeface = fonteUi; includeFontPadding = false
        })
        data.setTag(R.id.tag_asa_data, true)
        // TalkBack: na asa só aparece o número do dia ("2"); o leitor diz a data inteira (Revisão na Sala, 02/12/2026).
        falaNaHora(data) { android.text.format.DateUtils.formatDateTime(this, System.currentTimeMillis(),
            android.text.format.DateUtils.FORMAT_SHOW_DATE or android.text.format.DateUtils.FORMAT_SHOW_WEEKDAY) }
    }
    // TalkBack: o clima na asa é só "27°"; o leitor diz "Clima: 27° · Chuva 65% em 13 h" (a frase escondida da asa).
    (climaViews.txtTemp.parent as? View)?.let { clima -> falaNaHora(clima) {
        listOf(climaViews.txtTemp.text, climaViews.txtChuva.text).map { it?.toString().orEmpty() }.filter { it.isNotBlank() && it != "…" }
            .joinToString(" · ").let { if (it.isEmpty()) getString(R.string.cl_clima) else "${getString(R.string.cl_clima)}: $it" }
    } }
}

/**
 * O espaço para o texto do foco com a ilha parada no centro da tela ([BarraIlha.larguraFocoCentrada]): a largura máxima
 * do texto, sem passar por cima de nenhuma asa. Posições sem translação (deslize das asas).
 */
private fun MainActivity.larguraDoFoco(pilula: View, esquerda: View, direita: View, txt: View): Int {
    val maximo = dp(ILHA_FOCO_MAX + 160)
    val palco = pilula.parent as? View
    if (palco == null || pilula.width == 0 || esquerda.width == 0 || direita.width == 0) return dp(ILHA_FOCO_MAX)
    fun x(v: View) = IntArray(2).also { v.getLocationOnScreen(it) }[0] - v.translationX.toInt()
    val inicio = x(esquerda) + esquerda.width + dp(12)
    val fim = x(direita) - dp(12)
    val grupo = ilha.eventoGrupo?.takeIf { it.visibility == View.VISIBLE }?.width ?: 0
    val foco = if (txt.visibility == View.VISIBLE) txt.width + dp(29) else 0
    val resto = pilula.width - grupo - foco + dp(29)   // hora + folgas da ilha + o fio que entra
    val centroTela = x(palco) + palco.width / 2
    return BarraIlha.larguraFocoCentrada(inicio, fim, centroTela, resto, dp(80), maximo)
}

/** Quanto [v] (uma peça da faixa de cima) desliza para o centro quando a faixa recolhe: as asas somem atrás da ilha. */
internal fun MainActivity.asaDeslize(v: View): Float {
    val topo = topoRaiz as? ViewGroup ?: return 0f
    return when (topo.indexOfChild(v)) {
        0, 1 -> dp(ASA_DESLIZE).toFloat()
        2 -> -dp(ASA_DESLIZE).toFloat()
        else -> 0f
    }
}

/** Deslize das asas (dp): curto, para ler como "sair de trás da ilha" sem atravessar a tela. */
private const val ASA_DESLIZE = 80
