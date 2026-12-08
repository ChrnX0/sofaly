package br.paulo.tvlauncher.home

import br.paulo.tvlauncher.ClockAge
import br.paulo.tvlauncher.mostrarChance
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.player.Gravacoes
import br.paulo.tvlauncher.LembretesTv
import br.paulo.tvlauncher.MainActivity
import br.paulo.tvlauncher.MainActivity.Companion.ALTURA_TOPO
import br.paulo.tvlauncher.MainActivity.Companion.ILHA_PONTO_CALMO
import br.paulo.tvlauncher.MainActivity.Companion.ILHA_TEXTO_MAX
import br.paulo.tvlauncher.MainActivity.Companion.ILHA_VERMELHO
import br.paulo.tvlauncher.MainActivity.Companion.TOPO_PALCO
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.alarm.Agenda
import br.paulo.tvlauncher.alarm.NaoPerturbeTv
import br.paulo.tvlauncher.family.ModoVisita
import br.paulo.tvlauncher.listen.BarrasSom
import br.paulo.tvlauncher.network.CasaHA
import br.paulo.tvlauncher.screensaver.RelogioTela
import br.paulo.tvlauncher.recolherBarra

private const val WRAP = android.view.ViewGroup.LayoutParams.WRAP_CONTENT
private const val MATCH = android.view.ViewGroup.LayoutParams.MATCH_PARENT

/** Barra Ilha da HOME (BarraIlha: A+B+D, 18/11/2026). Saiu da MainActivity na refatoração de 21/11/2026. */

/**
 * Monta as duas peças da Ilha: o véu (atrás da barra aberta) e a pílula do centro (ponto laranja, hora, e o que está
 * acontecendo no sistema). Nenhuma é focável: com ▲ a barra de sempre volta,
 * com os botões de verdade (pausar, cancelar o timer, abrir o Diagnóstico).
 */
internal fun MainActivity.montarIlha(raiz: FrameLayout, topo: ViewGroup) {
    val veu = View(this).apply {
        background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xC70B0B0B.toInt(), 0x800B0B0B.toInt(), 0x000B0B0B))
        alpha = 0f
        // Só o degradê, nada sobreposto: o alpha vai direto na tinta, sem camada 1920x332 por quadro no esmaecer (#714).
        forceHasOverlappingRendering(false)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    raiz.addView(veu, raiz.indexOfChild(topo).coerceAtLeast(0), FrameLayout.LayoutParams(MATCH, dp(TOPO_PALCO + ALTURA_TOPO + 90)))
    ilha.veu = veu

    val sombra = 0x99000000.toInt()
    val canto = ilhaNoCanto()
    // Ponto calmo em branco apagado (crítica de design 19/11/2026): laranja só no foco; âmbar/vermelho seguem como semáforo.
    val ponto = View(this).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(ILHA_PONTO_CALMO) } }
    ilha.pontoView = ponto
    val hora = RelogioTela(this, data = false).apply {
        format12Hour = "HH:mm"; format24Hour = "HH:mm"
        // No canto (barra única, 28/11/2026): a hora grande e fina das Fileiras.
        setTextSize(TypedValue.COMPLEX_UNIT_SP, if (canto) 24f else 20f)
        setTextColor(Color.WHITE)
        typeface = if (canto) br.paulo.tvlauncher.settings.Fontes.nunito(this@montarIlha, 300) else Typeface.create(fonteUi, Typeface.BOLD)
        includeFontPadding = false
    }
    ilha.hora = hora
    val temp = texto(18f, textoClaro, fonteUi).apply { includeFontPadding = false; maxLines = 1 }
    // Trilho de estado (como os ícones de estado da Apple TV): gravando, não perturbe, visita, fone. Sem texto.
    val trilho = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        visibility = View.GONE
        setPaddingRelative(dp(10), 0, 0, 0)
    }
    ilha.trilho = trilho
    val contador = texto(Estilo.Leitura.DICA, textoClaro, fonteUi).apply {
        includeFontPadding = false; visibility = View.GONE
        background = GradientDrawable().apply { cornerRadius = dp(br.paulo.tvlauncher.Estilo.RAIO_PEQUENO).toFloat(); setStroke(dp(1), 0x40FFFFFF) }
        setPaddingRelative(dp(7), dp(2), dp(7), dp(2))
    }
    ilha.contador = contador
    fun copiarTemp() { temp.text = climaViews.txtTemp.text.toString().takeIf { it.isNotBlank() && it != "…" }.orEmpty(); temp.visibility = if (temp.text.isEmpty() || ilha.evento != null || ilhaNoCanto()) View.GONE else View.VISIBLE }   // a mesma regra de aplicarIlha: a ilha no canto não mostra a temperatura (30/11/2026)
    climaViews.txtTemp.addTextChangedListener(espelho { copiarTemp() })
    val icone = ImageView(this).apply { visibility = View.GONE }
    val barras = BarrasSom(this).apply { visibility = View.GONE }
    val txt = texto(18f, Estilo.TEXTO, fonteUi).apply {
        includeFontPadding = false; maxLines = 1; ellipsize = TextUtils.TruncateAt.END; maxWidth = dp(if (canto) ILHA_TEXTO_MAX + 120 else ILHA_TEXTO_MAX)
        if (canto) typeface = br.paulo.tvlauncher.settings.Fontes.nunito(this@montarIlha, 300)
    }
    val extra = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        visibility = View.GONE
        addView(icone, LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(8) })
        addView(barras, LinearLayout.LayoutParams(dp(11), dp(12)).apply { marginEnd = dp(8) })
        addView(txt)
    }
    val pilula = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = if (canto) Estilo.fundo(this@montarIlha, ILHA_VIDRO, 21, 0x1FFFFFFF) else GradientDrawable().apply {
            cornerRadius = dp(br.paulo.tvlauncher.Estilo.RAIO).toFloat(); setColor(0xC70B0B0B.toInt()); setStroke(dp(1), 0x1FFFFFFF)
        }
        setPaddingRelative(dp(14), 0, dp(16), 0)
        // O leitor de tela lê a fila inteira (antes a pílula era invisível para ele e para o MCP).
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        // Sem região viva (caça TalkBack lento, 02/12/2026): numa região viva o Android manda um TYPE_WINDOW_CONTENT_CHANGED
        // na hora, sem juntar, a cada setter de qualquer filho: o relógio a cada minuto, o timer a cada segundo, 12 de uma
        // vez quando chegava um evento e 6-16 a cada passo do foco na faixa de cima. O que chega na fila é anunciado em
        // [atualizarIlha] (anunciarIlha), uma vez.
        if (canto) {
            // Barra única (Paulo, 28/11/2026: "uma fusão do que temos hoje com a nossa ilha"): a Ilha e a pílula de status
            // das Fileiras viram uma só, no alto à direita: [ponto] [evento] | Wi-Fi, engrenagem, hora. Ancorada na
            // direita, ela cresce para a esquerda quando chega um evento. A temperatura sai (o clima está em Ferramentas).
            // Ilha mais limpa (Paulo, 30/11/2026, ideia 2): sem Wi-Fi e engrenagem fixos. Sem internet a Ilha já mostra o
            // evento em vermelho; as Configurações estão no perfil e em Ferramentas. Fica: [ponto][evento] | hora.
            temp.visibility = View.GONE
            addView(LinearLayout(this@montarIlha).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(ponto, LinearLayout.LayoutParams(dp(7), dp(7)))
                addView(extra, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = dp(10) })
                addView(contador, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = dp(10) })
                addView(trilho)
                addView(View(this@montarIlha).apply { setBackgroundColor(0x33FFFFFF) },
                    LinearLayout.LayoutParams(dp(1), dp(20)).apply { marginStart = dp(12); marginEnd = dp(12) })
            }.also { ilha.eventoGrupo = it }, LinearLayout.LayoutParams(WRAP, WRAP))
            addView(hora)
            // Com o foco na faixa de cima, a Ilha explica o item em foco ao lado da hora (como a Dynamic Island que cresce).
            addView(View(this@montarIlha).apply { setBackgroundColor(0x33FFFFFF); visibility = View.GONE }.also { ilha.focoFio = it },
                LinearLayout.LayoutParams(dp(1), dp(20)).apply { marginStart = dp(14); marginEnd = dp(14) })
            addView(texto(20f, Estilo.TEXTO, fonteUi).apply {
                includeFontPadding = false; isSingleLine = true; ellipsize = TextUtils.TruncateAt.END; maxWidth = dp(ILHA_FOCO_MAX)
                visibility = View.GONE
            }.also { ilha.focoTexto = it })
        } else {
            addView(ponto, LinearLayout.LayoutParams(dp(8), dp(8)).apply { marginEnd = dp(10) })
            addView(hora)
            addView(trilho)
            addView(temp, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = dp(10) })
            addView(extra, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = dp(12) })
            addView(contador, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = dp(10) })
        }
    }
    // Os filhos (ponto, evento, hora, texto do foco) saem do leitor: a pílula fala por eles, e as mudanças deles não avisam.
    br.paulo.tvlauncher.home.ReaderQuiet.speaksForChildren(pilula)
    // A hora entra no que o leitor lê na hora em que ele pergunta (nó do leitor): o relógio da pílula é enfeite
    // (ReaderQuiet), então o tique do minuto não vira aviso. Com fila: "fila. 14:50"; vazia: só a hora. Instalado já na
    // montagem (caça r31, 03/12/2026: só entrava quando chegava o primeiro evento, e a HOME que nascia sem fila deixava a
    // pílula muda) e lido da fila atual, que também muda só no texto (o timer contando, a música seguinte).
    falaNaHora(pilula) { BarraIlha.falaDaPilula(ilha.fila, android.text.format.DateFormat.getTimeFormat(this).format(java.util.Date())) }
    // Pílula SEMPRE no centro (Paulo, 22/11/2026: "dinâmica" = se adapta ao que aparece nela). Mora numa faixa da
    // largura da tela só dela: a troca de tamanho anima nessa faixa (cresce/encolhe para os dois lados igual, como a
    // Dynamic Island) sem animar mais nada da HOME.
    val palco = FrameLayout(this).apply { clipChildren = false; clipToPadding = false; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
    // Barra única (Paulo, 30/11/2026, "Asas"): a ilha mora no CENTRO; quando o foco sobe, as asas saem de trás dela.
    palco.addView(pilula, FrameLayout.LayoutParams(WRAP, dp(if (canto) 42 else 40), Gravity.CENTER_HORIZONTAL))
    raiz.addView(palco, FrameLayout.LayoutParams(MATCH, dp(42), Gravity.TOP).apply {
        topMargin = dp(TOPO_PALCO + (ALTURA_TOPO - 40) / 2)
    })
    // 18sp, a menor letra da HOME (TelasTest, 25/11/2026: com 15sp a dica "amanhã 6:45 · ▲ para abrir" ficava abaixo).
    val dica = texto(18f, Estilo.TEXTO, fonteUi).apply {
        includeFontPadding = false; maxLines = 1; ellipsize = TextUtils.TruncateAt.END; maxWidth = dp(ILHA_TEXTO_MAX + 200)
        background = GradientDrawable().apply { cornerRadius = dp(br.paulo.tvlauncher.Estilo.RAIO).toFloat(); setColor(0xE60B0B0B.toInt()); setStroke(dp(1), 0x26FFFFFF) }
        setPaddingRelative(dp(16), dp(8), dp(16), dp(8))
        alpha = 0f
    }
    // A pílula já lê a fila inteira; a dica que cresce embaixo é enfeite (o texto, a subida e o esmaecer não avisam).
    br.paulo.tvlauncher.home.ReaderQuiet.decorative(dica)
    raiz.addView(dica, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
        topMargin = dp(TOPO_PALCO + (ALTURA_TOPO - 40) / 2 + 46)
    })
    ilha.dica = dica
    ilha.pilula = pilula; ilha.extra = extra; ilha.icone = icone; ilha.barras = barras; ilha.texto = txt; ilha.temp = temp
    copiarTemp()
    // As pílulas da barra mudam por todo lado (timer a cada segundo, rádio, rede): a Ilha lê o estado delas a cada
    // arrumação da tela. Barato: monta um Estado pequeno e só mexe na pílula quando o evento muda.
    ouvintesJanela.layout { atualizarIlha() }
    if (canto) montarAsas(topo, pilula)
    atualizarIlha()
    ui.post(tarefasIlha.tique)
}

/** A Ilha mora no alto à direita, junto com Wi-Fi, engrenagem e hora (barra única; 28/11/2026). */
internal fun MainActivity.ilhaNoCanto(): Boolean = cruz != null

/**
 * Ilha com asas (barra única; Paulo escolheu a opção C em 30/11/2026, maquete https://claude.ai/artifact/TZSgB9oBjxPUPZ68iQc5mB).
 * A ilha fica no centro e não sai dali. A faixa de cima vira duas asas, cada uma numa caixa cheia sem contorno (a das
 * Configurações): à esquerda perfil, busca e voz; à direita câmbio, clima e data (o clima mudou de asa em 01/12/2026). A hora sai da asa (a ilha já mostra).
 * Ao abrir e fechar, as asas deslizam de trás da ilha para os lados ([asaDeslize]).
 */
private fun MainActivity.montarAsas(topo: ViewGroup, pilula: View) {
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
    pilulas.cotacao.contentDescription = getString(R.string.hc_cotacao_rotulo)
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
 * O que o leitor de tela diz em [v], calculado na hora em que ele pergunta (não fica velho como uma contentDescription
 * gravada: a hora e o clima mudam sozinhos). Acessibilidade, 02/12/2026.
 */
internal fun falaNaHora(v: View, texto: () -> String) {
    v.accessibilityDelegate = object : View.AccessibilityDelegate() {
        override fun onInitializeAccessibilityNodeInfo(host: View, info: android.view.accessibility.AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(host, info)
            info.contentDescription = texto()
        }
    }
}

/**
 * Ilha selecionável (Paulo escolheu em 01/12/2026, prévia https://claude.ai/artifact/9Rzok6t6euFAGADbQZRZK2; no lugar do
 * balão do foco, que ele recusou: "onde isso é inteligente?"). Os itens vivos (tocando agora, despertador, timer e os
 * avisos) saem da asa da esquerda e moram numa gaveta presa embaixo da ilha, sempre no centro. Parada, a ilha mostra a
 * hora e o evento da vez. Com o foco nela, a gaveta desce com a data e um chip por item: os chips SÃO as pílulas de
 * sempre (OK pausa, abre os despertadores, cancela o timer). ◀ ▶ andam entre os chips e, passando da ponta, vão para a
 * asa. Sem item vivo a ilha não pega foco (o ▲ vai direto para as asas).
 */
private fun MainActivity.montarGaveta(pilula: View) {
    val palco = pilula.parent as? View ?: return
    val raiz = palco.parent as? ViewGroup ?: return
    val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    for (c in listOf<View>(tocando.capsula, pilulas.avisos)) {
        (c.parent as? ViewGroup)?.removeView(c)
        c.background = null
        chips.addView(c, LinearLayout.LayoutParams(WRAP, dp(ALTURA_TOPO)))
    }
    // Texto de aviso longo ("Playon vence em 3 dias", aniversário com nome e idade) não estica o chip sem fim.
    limitarTextos(pilulas.avisos, dp(GAVETA_TEXTO_MAX))
    // Muitos itens (música, alarme, timer, contagem...) não cabem: a fileira rola, e o chip em foco entra na tela
    // (Revisão do #829: sem isto os últimos chips ficavam com largura 0 e o foco parava num chip invisível).
    val rolo = android.widget.HorizontalScrollView(this).apply {
        // O HorizontalScrollView nasce focável e, com ele no caminho, [chipsVivos] devolvia o rolo no lugar dos chips
        // (Revisão do #832): a ilha pegava foco sem item vivo e o ▲ até o chip se perdia. Quem foca é o chip.
        isFocusable = false
        isHorizontalScrollBarEnabled = false
        isHorizontalFadingEdgeEnabled = true
        setFadingEdgeLength(dp(24))
        clipToPadding = false
        addView(chips, ViewGroup.LayoutParams(WRAP, WRAP))
    }
    val padrao = android.text.format.DateFormat.getBestDateTimePattern(resources.configuration.locales[0], "EEEMMMMd")
    val data = RelogioTela(this, data = true).apply {
        format12Hour = padrao; format24Hour = padrao
        textSize = Estilo.Leitura.DICA
        setTextColor(textoClaro); typeface = fonteUi; includeFontPadding = false
    }
    val gaveta = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        // Sem contorno (Paulo, 01/12/2026: "feia com esses contornos estranhos"): o vidro mais fechado e uma sombra.
        background = Estilo.fundo(this@montarGaveta, GAVETA_VIDRO, 24)
        elevation = dp(8).toFloat()
        setPaddingRelative(dp(8), dp(8), dp(8), dp(2))
        visibility = View.GONE
        // Fechada, nenhum chip recebe o foco (a busca de foco do Android acharia os que estão VISIBLE dentro dela).
        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        addView(data, LinearLayout.LayoutParams(WRAP, WRAP))
        addView(rolo, LinearLayout.LayoutParams(WRAP, WRAP))
    }
    // Margens iguais dos dois lados: a gaveta segue no centro e nunca encosta nas bordas da tela.
    raiz.addView(gaveta, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
        topMargin = ((palco.layoutParams as? ViewGroup.MarginLayoutParams)?.topMargin ?: 0) + dp(46)
        marginStart = dp(GAVETA_MARGEM); marginEnd = dp(GAVETA_MARGEM)
    })
    ilha.gaveta = gaveta
    pilula.setOnFocusChangeListener { _, tem -> if (tem) abrirGaveta(null) }
    // O foco saiu da gaveta (para a asa, para os cards): ela sobe e a ilha volta a ser só hora e evento.
    ouvintesJanela.focus { _, novo ->
        if (novo != null && novo !== pilula && !naGaveta(novo)) fecharGaveta()
        else if (novo != null && naGaveta(novo)) recolherChips(gaveta, novo)
    }
    atualizarFocoDaIlha()
}

/** Guarda como o chip era antes de virar só ícone, para voltar ao que era (textos, folgas e medida mínima). */
private class ChipGuardado(
    val textos: List<Pair<TextView, Int>>, val padIni: Int, val padFim: Int, val minLarg: Int,
    val ultimo: View?, val margemFim: Int,
)
private val chipsGuardados = java.util.WeakHashMap<View, ChipGuardado>()

private fun textosDe(v: View, saida: MutableList<TextView> = ArrayList()): List<TextView> {
    if (v is TextView) saida += v
    if (v is ViewGroup) for (i in 0 until v.childCount) textosDe(v.getChildAt(i), saida)
    return saida
}

/**
 * Ilha híbrida (Paulo, 01/12/2026: "a ilha e a faixa se integram"; sem dica de teclas): na gaveta só o chip em foco mostra
 * o texto inteiro; os outros ficam só com o ícone, e quem olha vê o que há ali sem ler uma linha de ajuda. [foco] é a view
 * com o foco (um chip ou algo dentro dele). Fechando a gaveta, tudo volta ao que era ([restaurarChips]).
 */
internal fun recolherChips(g: ViewGroup, foco: View) {
    val chips = chipsVivos(g)
    val doFoco = chips.firstOrNull { c -> generateSequence(foco) { it.parent as? View }.any { it === c } }
    for (c in chips) {
        if (c === doFoco) restaurarChip(c) else recolherChip(c)
    }
}

internal fun restaurarChips(g: ViewGroup) {
    for (i in 0 until g.childCount) restaurarArvore(g.getChildAt(i))
}

private fun restaurarArvore(v: View) {
    restaurarChip(v)
    if (v is ViewGroup) for (i in 0 until v.childCount) restaurarArvore(v.getChildAt(i))
}

private fun recolherChip(c: View) {
    if (c in chipsGuardados) return
    val ctx = c.context
    val textos = textosDe(c).map { it to it.visibility }
    val ultimo = (c as? ViewGroup)?.let { g -> (0 until g.childCount).map { g.getChildAt(it) }.lastOrNull { it.visibility != View.GONE } }
    chipsGuardados[c] = ChipGuardado(textos, c.paddingStart, c.paddingEnd, c.minimumWidth, ultimo,
        (ultimo?.layoutParams as? ViewGroup.MarginLayoutParams)?.marginEnd ?: 0)
    for ((t, _) in textos) t.visibility = View.GONE
    // Só o ícone: folga igual dos dois lados e sem a folga do fim, como as pílulas das asas (compactarSoIcone).
    c.setPaddingRelative(Estilo.dp(ctx, 10), 0, Estilo.dp(ctx, 10), 0)
    c.minimumWidth = Estilo.dp(ctx, 40)
    if (ultimo != null) (ultimo.layoutParams as? ViewGroup.MarginLayoutParams)?.let { it.marginEnd = 0; ultimo.layoutParams = it }
}

private fun restaurarChip(c: View) {
    val g = chipsGuardados.remove(c) ?: return
    for ((t, vis) in g.textos) t.visibility = vis
    c.setPaddingRelative(g.padIni, c.paddingTop, g.padFim, c.paddingBottom)
    c.minimumWidth = g.minLarg
    g.ultimo?.let { u -> (u.layoutParams as? ViewGroup.MarginLayoutParams)?.let { it.marginEnd = g.margemFim; u.layoutParams = it } }
}

private fun limitarTextos(g: ViewGroup, max: Int) {
    for (i in 0 until g.childCount) when (val f = g.getChildAt(i)) {
        is TextView -> { f.maxWidth = max; f.isSingleLine = true; f.ellipsize = TextUtils.TruncateAt.END }
        is ViewGroup -> limitarTextos(f, max)
    }
}

/** Fechada ou fechando: o fade de fechar ainda está VISIBLE, mas já bloqueou o foco dos chips (Revisão do #829). */
private fun gavetaFechada(g: View): Boolean =
    g.visibility != View.VISIBLE || (g as? ViewGroup)?.descendantFocusability == ViewGroup.FOCUS_BLOCK_DESCENDANTS

internal fun MainActivity.naGaveta(v: View): Boolean {
    val g = ilha.gaveta ?: return false
    return generateSequence(v) { it.parent as? View }.any { it === g }
}

/** Os chips que estão de pé (pílulas focáveis e visíveis, sem contar a própria gaveta, que pode estar fechada). */
internal fun chipsVivos(g: ViewGroup): List<View> {
    val r = ArrayList<View>()
    fun andar(v: View) {
        if (v.visibility != View.VISIBLE) return
        // O rolo (HorizontalScrollView) é só o trilho dos chips: nunca conta como chip, mesmo se algum dia ficar focável.
        if (v !== g && v.isFocusable && v !is android.widget.HorizontalScrollView) { r += v; return }
        if (v is ViewGroup) for (i in 0 until v.childCount) andar(v.getChildAt(i))
    }
    for (i in 0 until g.childCount) andar(g.getChildAt(i))
    return r
}

/** Abre a gaveta e põe o foco em [alvo] (um chip dela) ou no primeiro chip. */
internal fun MainActivity.abrirGaveta(alvo: View?) {
    val g = ilha.gaveta ?: return
    val chips = chipsVivos(g)
    if (chips.isEmpty()) { atualizarFocoDaIlha(); return }
    if (gavetaFechada(g)) {
        ui.removeCallbacks(tarefasIlha.encolhe); ilha.dica?.animate()?.cancel(); ilha.dica?.alpha = 0f
        g.descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
        g.visibility = View.VISIBLE
        g.animate().cancel()
        if (semAnimacoes()) { g.alpha = 1f; g.translationY = 0f }
        else {
            // Reabrindo no meio do fade de fechar, a animação parte de onde está (sem piscar).
            if (g.alpha == 1f) { g.alpha = 0f; g.translationY = -dp(8).toFloat() }
            g.animate().alpha(1f).translationY(0f).setDuration(br.paulo.tvlauncher.DesignTokens.MS_FAST).setInterpolator(Estilo.curva()).start()
        }
    }
    val destino = alvo?.takeIf { it in chips } ?: chips.first()
    g.post {
        if (gavetaFechada(g)) return@post
        if (!destino.hasFocus()) destino.requestFocus()
        // Aberta, a ilha não é mais um destino (▲ num chip não volta para ela). Só DEPOIS de o chip ter o foco: tirar o
        // focável da pílula ainda focada faz o Android limpar o foco e mandá-lo para a 1ª view focável da tela, e a
        // gaveta fechava na hora (Revisão do #829: vindo da asa com ◀ ▶ a gaveta piscava e fechava).
        if (destino.hasFocus()) ilha.pilula?.isFocusable = false
    }
}

internal fun MainActivity.fecharGaveta() {
    val g = ilha.gaveta ?: return
    if (gavetaFechada(g)) return
    g.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
    restaurarChips(g)
    g.animate().cancel()
    if (semAnimacoes()) g.visibility = View.GONE
    else g.animate().alpha(0f).translationY(-dp(8).toFloat()).setDuration(br.paulo.tvlauncher.DesignTokens.MS_FAST)
        .withEndAction { g.visibility = View.GONE }.start()
    atualizarFocoDaIlha()
}

/** A ilha pega foco só fechada e com algum item vivo; aberta sem item (o timer acabou), ela fecha. */
internal fun MainActivity.atualizarFocoDaIlha() {
    val g = ilha.gaveta ?: return
    val p = ilha.pilula ?: return
    // A pílula com o foco não perde o focável aqui (o Android jogaria o foco longe); [abrirGaveta] tira depois.
    if (p.hasFocus()) return
    val tem = chipsVivos(g).isNotEmpty()
    val focavel = tem && gavetaFechada(g)
    if (p.isFocusable != focavel) p.isFocusable = focavel
    if (!tem && !gavetaFechada(g) && !g.hasFocus()) fecharGaveta()
}

/** ▲ saindo da cruz com um evento na ilha: o chip dele (a gaveta abre antes, senão o chip não aceita o foco). */
internal fun MainActivity.focarBotaoDaIlha(b: View) {
    if (ilha.gaveta != null && naGaveta(b)) abrirGaveta(b) else b.requestFocus()
}

/** Gaveta da ilha: o vidro da ilha mais fechado (ela está em foco), sem contorno. */
private const val GAVETA_VIDRO = 0xF0222222.toInt()
/** Até onde a gaveta vai (dp de cada lado da tela de 960) e o máximo de um texto de aviso num chip. */
private const val GAVETA_MARGEM = 160
private const val GAVETA_TEXTO_MAX = 240

/** Esconde os textos de [g] sem apagá-los: quem lê o texto continua lendo. */
private fun esconderTextos(g: ViewGroup) {
    for (i in 0 until g.childCount) when (val f = g.getChildAt(i)) {
        is TextView -> f.visibility = View.GONE
        is ViewGroup -> esconderTextos(f)
    }
}

/**
 * Pílula que ficou só com o ícone (despertador, timer, vencimento): sem a folga que era do texto. O despertador tinha
 * 56 dp para um ícone de 20 (14 + 14 de margem e 8 entre ícone e texto), e no foco virava uma placa larga só com o ícone.
 * Agora 40 dp, quase redonda; a asa da esquerda encolhe e sobra espaço para o texto do foco na ilha (Revisão, 01/12/2026).
 */
internal fun compactarSoIcone(g: ViewGroup) {
    if (g.isFocusable && g is LinearLayout && (0 until g.childCount).none { (g.getChildAt(it) as? TextView)?.visibility == View.VISIBLE }) {
        // Só o último visível perde a margem do fim (era a folga até o texto). Entre a capa e as barras do "Tocando
        // agora" o espaço fica; zerar só as ImageView deixava as barras com 8 dp sobrando à direita (Revisão, #787).
        (0 until g.childCount).map { g.getChildAt(it) }.lastOrNull { it.visibility != View.GONE }?.let { v ->
            (v.layoutParams as? ViewGroup.MarginLayoutParams)?.let { it.marginEnd = 0; v.layoutParams = it }
        }
        g.setPaddingRelative(Estilo.dp(g.context, 10), 0, Estilo.dp(g.context, 10), 0)
        g.minimumWidth = Estilo.dp(g.context, 40)
    }
    for (i in 0 until g.childCount) (g.getChildAt(i) as? ViewGroup)?.let { compactarSoIcone(it) }
}

/** A cor de um ícone da asa: a exclusiva dele nos temas coloridos, creme nos outros e no alto contraste. */
private fun corDoIconeDaAsa(tipo: String): Int =
    if (br.paulo.tvlauncher.settings.SystemLook.atual.iconeColorido && !Estilo.altoContraste)
        br.paulo.tvlauncher.settings.IconPalette.cor(tipo) else br.paulo.tvlauncher.DesignTokens.CREAM

/**
 * O que a Ilha mostra com o foco em [v] (um item da faixa de cima): o texto que a asa escondeu. Clima = a linha da
 * chuva; data = a data por extenso; botões só de ícone = o nome deles; o resto = os textos de dentro, juntos.
 */
internal fun MainActivity.detalheDoFoco(v: View): String {
    fun dentro(alvo: View) = generateSequence(alvo as View?) { it.parent as? View }.any { it === v }
    // Pela temperatura, não pela linha da chuva (que já saiu da asa e fez a Ilha mostrar só "23°", Sala v480148).
    // Sem linha de chuva, a Ilha mostra a máxima e a mínima do dia.
    if (dentro(climaViews.txtTemp)) return climaViews.txtChuva.text?.toString()?.takeIf { it.isNotBlank() }
        ?: listOf(climaViews.txtMax.text, climaViews.txtMin.text).map { it?.toString().orEmpty() }.filter { it.any(Char::isDigit) }.joinToString("   ")
            .ifEmpty { climaViews.txtTemp.text.toString() }
    // Dia da semana curto ("Seg., 30 de novembro"; Paulo 30/11/2026): por extenso não cabia parado no vão entre as asas.
    if (v.getTag(R.id.tag_asa_data) == true) return android.text.format.DateFormat.format(
        android.text.format.DateFormat.getBestDateTimePattern(resources.configuration.locales[0], "EEEMMMMd"), System.currentTimeMillis()).toString()
            .replaceFirstChar { it.titlecase(resources.configuration.locales[0]) }
    if (dentro(pilulas.txtCotacao)) return pilulas.txtCotacao.text.toString()
    val textos = mutableListOf<String>()
    fun juntar(f: View) {
        if (f is TextView) f.text?.toString()?.trim()?.takeIf { it.isNotEmpty() && it != "·" && it != "…" }?.let { textos += it }
        if (f is ViewGroup) for (i in 0 until f.childCount) juntar(f.getChildAt(i))
    }
    juntar(v)
    return textos.joinToString(" · ").ifEmpty { v.contentDescription?.toString().orEmpty() }
}

/** Cotação: uma moeda com o cifrão, no traço dos ícones de linha (as setas ⇄ pareciam um botão sem rótulo, Sala 30/11). */
internal class CambioGlyph(private val cor: Int) : Drawable() {
    private val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        style = android.graphics.Paint.Style.STROKE; strokeCap = android.graphics.Paint.Cap.ROUND; strokeJoin = android.graphics.Paint.Join.ROUND; color = cor
    }
    override fun draw(c: android.graphics.Canvas) {
        val b = bounds
        val s = minOf(b.width(), b.height()).toFloat()
        val x = b.exactCenterX() - s / 2; val y = b.exactCenterY() - s / 2
        fun px(f: Float) = x + s * f
        fun py(f: Float) = y + s * f
        p.strokeWidth = s * 0.09f
        c.drawCircle(px(0.5f), py(0.5f), s * 0.42f, p)
        t.textSize = s * 0.56f
        c.drawText("$", px(0.5f), py(0.5f) - (t.ascent() + t.descent()) / 2, t)
    }
    private val t = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = cor; textAlign = android.graphics.Paint.Align.CENTER; typeface = android.graphics.Typeface.DEFAULT_BOLD
    }
    override fun setAlpha(a: Int) { p.alpha = a; t.alpha = a }
    override fun setColorFilter(f: android.graphics.ColorFilter?) { p.colorFilter = f; t.colorFilter = f }
    @Deprecated("Deprecated in Java") override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
}

/** Largura máxima do detalhe do foco na Ilha (dp): cabe "Chuva 65% em 13 h" e o título de uma música. */
private const val ILHA_FOCO_MAX = 300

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

/** Vidro da pílula do canto: o grafite translúcido da pílula das Fileiras. */
private const val ILHA_VIDRO = 0x8C282828.toInt()

/** Fora da thread da tela: o que a Ilha lê de banco/agenda/sistema. Modo visita fecha a agenda (como no "Bom dia") e o resumo de uso. */
internal fun MainActivity.lerFontesIlha() {
    val agora = System.currentTimeMillis()
    val hm = android.text.format.DateFormat.getTimeFormat(this)
    ilha.lembrete = runCatching {
        LembretesTv.listar(this).filter { it.inicio + BarraIlha.LEMBRETE_ATRASO_MS > agora }.minByOrNull { it.inicio }
            ?.let { "${it.titulo} · ${hm.format(java.util.Date(it.inicio))}" to it.inicio }
    }.getOrNull()
    val visita = runCatching { ModoVisita.ativo(this) }.getOrDefault(false)
    ilha.agenda = if (visita) null else runCatching {
        Agenda.eventosDaTv(this, agora - BarraIlha.AGENDA_ATRASO_MS, agora + BarraIlha.AGENDA_JANELA_MS)
            .filter { !it.diaInteiro && it.inicio + BarraIlha.AGENDA_ATRASO_MS > agora }.minByOrNull { it.inicio }
            ?.let { "${it.titulo} · ${hm.format(java.util.Date(it.inicio))}" to it.inicio }
    }.getOrNull()
    // Céu da noite: só evento de verdade, visível daqui, com céu limpo; a pílula entra 3 h antes e sai no fim.
    ilha.ceu = runCatching {
        br.paulo.tvlauncher.weather.NightSkyTv.semEsperar(this, agora)?.takeIf { br.paulo.tvlauncher.weather.NightSky.naIlha(it, agora) }
            ?.let { br.paulo.tvlauncher.weather.NightSkyTv.textoIlha(this, it) to it.kind }
    }.getOrNull()
    // A Sofy (24/11/2026): o recado dela para a home e, de manhã, o que ela viu e fez de madrugada.
    ilha.sofy = runCatching { br.paulo.tvlauncher.observer.SofyTv.islandLine(this) }.getOrNull()
    ilha.sofyManha = runCatching { br.paulo.tvlauncher.observer.SofyTv.morningLine(this) }.getOrNull()
    // Recado da família não lido (Brainstorm item 10): fica na Ilha até alguém marcar como lido no painel rápido.
    ilha.recado = runCatching {
        br.paulo.tvlauncher.family.Mural.linhaIlha(br.paulo.tvlauncher.family.Mural.visiveis(this),
            { getString(R.string.mur_ilha_um, it) }, { n, u -> getString(R.string.mur_ilha_varios, n, u) })
    }.getOrNull()
    // Retrospectiva da semana (caça 03/12/2026): a mesma linha do descanso, fora da thread da tela. "Sua TV no ano" fica
    // só no descanso (idle), não na HOME ativa; no modo visita, nada (SleepingIsland.resumo).
    ilha.resumo = runCatching { br.paulo.tvlauncher.screensaver.SleepingIsland.resumo(this, agora) }.getOrNull()
    val ind = HashSet<BarraIlha.Indicador>()
    if (runCatching { Gravacoes.resumoParaHome(this) }.getOrNull() != null) ind += BarraIlha.Indicador.GRAVANDO   // grava no ":player"
    if (runCatching { NaoPerturbeTv.motivoAgora(this) }.getOrNull() != null) ind += BarraIlha.Indicador.NAO_PERTURBE
    if (visita) ind += BarraIlha.Indicador.VISITA
    if (foneLigado()) ind += BarraIlha.Indicador.FONE
    ilha.indicadores = ind
}

/** Fone com fio, Bluetooth (A2DP/BLE) ou aparelho auditivo como saída de som agora. */
internal fun MainActivity.foneLigado(): Boolean = runCatching {
    val am = getSystemService(android.media.AudioManager::class.java) ?: return false
    val fones = setOf(android.media.AudioDeviceInfo.TYPE_WIRED_HEADPHONES, android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET,
        android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, android.media.AudioDeviceInfo.TYPE_BLE_HEADSET,
        android.media.AudioDeviceInfo.TYPE_HEARING_AID)
    am.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS).any { it.type in fones }
}.getOrDefault(false)

/** A pílula da barra aberta que responde ao evento (null = o evento não tem botão próprio). */
internal fun MainActivity.botaoDoEvento(e: BarraIlha.Evento?): View? = when (e?.tipo) {
    BarraIlha.Tipo.SEM_INTERNET -> semRede.pilula
    BarraIlha.Tipo.TIMER -> pilulas.timer
    BarraIlha.Tipo.ALARME -> pilulas.alarme
    BarraIlha.Tipo.TOCANDO -> tocando.pilula
    BarraIlha.Tipo.ANIVERSARIO -> pilulas.aniversario
    BarraIlha.Tipo.JOGO -> pilulas.jogo
    BarraIlha.Tipo.VENCIMENTO -> pilulas.vencimento
    BarraIlha.Tipo.SERVICO_FORA -> pilulas.servico
    BarraIlha.Tipo.LEMBRETE_CASA -> pilulas.lembreteCasa
    BarraIlha.Tipo.CONTAGEM -> pilulas.contagem
    else -> null
}

internal fun MainActivity.pintarTrilho(t: BarraIlha.Trilho) {
    val box = ilha.trilho ?: return
    if (t == ilha.trilhoMostrado) return
    ilha.trilhoMostrado = t
    box.removeAllViews()
    for (i in t.mostrar) {
        val ic: Drawable = when (i) {
            BarraIlha.Indicador.GRAVANDO -> IconeLinha(IconeLinha.Tipo.GRAVAR, corDada = ILHA_VERMELHO)
            BarraIlha.Indicador.NAO_PERTURBE -> IconeLinha(IconeLinha.Tipo.LUA, fracaoLua = 0.22, corDada = IconeLinha.corDoTema(IconeLinha.Tipo.LUA, 0xFFD9D5CF.toInt()))
            BarraIlha.Indicador.VISITA -> IconeLinha(IconeLinha.Tipo.PESSOA, corDada = IconeLinha.corDoTema(IconeLinha.Tipo.PESSOA, 0xFFD9D5CF.toInt()))
            BarraIlha.Indicador.FONE -> IconeLinha(IconeLinha.Tipo.FONE, corDada = IconeLinha.corDoTema(IconeLinha.Tipo.FONE, 0xFFD9D5CF.toInt()))
        }
        box.addView(ImageView(this).apply { setImageDrawable(ic) }, LinearLayout.LayoutParams(dp(15), dp(15)).apply { marginStart = dp(6) })
    }
    if (t.resto > 0) box.addView(texto(Estilo.Leitura.DICA, textoClaro, fonteUi).apply { text = "+${t.resto}"; includeFontPadding = false },
        LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = dp(6) })
    box.visibility = if (t.mostrar.isEmpty()) View.GONE else View.VISIBLE
}

internal fun MainActivity.atualizarIlha() {
    val pilula = ilha.pilula ?: return
    fun TextView.se(p: View) = text?.toString()?.takeIf { p.visibility == View.VISIBLE || p in pilulas.cortadas }
    val agora = System.currentTimeMillis()
    val fila = BarraIlha.fila(BarraIlha.Estado(
        semInternet = semRede.txt.se(semRede.pilula),
        campainha = CasaHA.campainhaEm.takeIf { it > 0 }?.let {
            "${getString(R.string.casa_campainha)} · ${android.text.format.DateFormat.getTimeFormat(this).format(java.util.Date(it))}" },
        campainhaHaMs = CasaHA.campainhaEm.takeIf { it > 0 }?.let { agora - it },
        timer = pilulas.txtTimer.se(pilulas.timer),
        alarme = pilulas.txtAlarme.se(pilulas.alarme),
        alarmeFaltaMs = alarmeEm?.let { it - agora },
        lembrete = ilha.lembrete?.first,
        lembreteFaltaMs = ilha.lembrete?.let { it.second - agora },
        tocandoTitulo = tocando.titulo.se(tocando.capsula),
        tocando = tocando.barras.tocando,
        agenda = ilha.agenda?.first,
        agendaFaltaMs = ilha.agenda?.let { it.second - agora },
        aniversario = pilulas.txtAniversario.se(pilulas.aniversario),
        jogo = pilulas.txtJogo.se(pilulas.jogo),
        vencimento = pilulas.txtVencimento.se(pilulas.vencimento),
        servicoFora = pilulas.txtServico.se(pilulas.servico),
        lembreteCasa = pilulas.txtLembreteCasa.se(pilulas.lembreteCasa),
        contagem = pilulas.txtContagem.se(pilulas.contagem),
        ceu = ilha.ceu?.first,
        // O clima renova a cada 15 min; um aviso de mais de 90 min (TV sem rede) já não vale.
        sofy = ilha.sofy?.text,
        recado = ilha.recado,
        sol = ilha.uv?.takeIf { ClockAge.of(it.second, agora) < 90 * 60_000L }?.let { getString(R.string.ilha_uv, it.first) },
        resumo = ilha.resumo,
        amanha = runCatching { br.paulo.tvlauncher.weather.TomorrowLine.ler(this, agora) }.getOrNull(),
    ))
    pintarTrilho(BarraIlha.trilho(ilha.indicadores))
    atualizarFocoDaIlha()
    if (fila != ilha.fila && BarraIlha.mesmaEstrutura(ilha.fila, fila)) {
        // Só o texto mudou (o timer conta a cada segundo): não reinicia o rodízio nem repete o anúncio do TalkBack.
        ilha.fila = fila
        BarraIlha.agora = BarraIlha.paraMcp(fila)
    } else if (fila != ilha.fila) {
        val novo = BarraIlha.chegou(ilha.fila, fila)
        ilha.passo = BarraIlha.passoDepois(novo ?: ilha.evento, fila)   // o que chegou vai para a tela na hora
        if (novo != null) crescerIlha(novo)
        ilha.fila = fila
        // Sem a hora quando há fila: a descrição só muda quando a fila muda, e a hora nela ficava velha (visto na Sala,
        // v464530: "11 : 17" às 11:20). O leitor de tela anuncia a fila; a hora ele lê quando a fila está vazia.
        // A hora: o texto da ilha é "14 : 50" (com espaços, o leitor podia ler pela metade, Revisão 02/12/2026). Fila vazia
        // = a hora formatada na hora em que o TalkBack pergunta.
        val desc = if (fila.isEmpty()) null else BarraIlha.descricao("", fila).removePrefix(". ")
        pilula.contentDescription = desc
        anunciarIlha(pilula, desc)
        // O que o leitor lê na hora (a fila atual e a hora) vem de falaNaHora, instalado em montarIlha.
        BarraIlha.agora = BarraIlha.paraMcp(fila)
        (ilha.pontoView?.background as? GradientDrawable)?.setColor(when (BarraIlha.ponto(fila)) {
            BarraIlha.Ponto.ALERTA -> ILHA_VERMELHO
            BarraIlha.Ponto.ATENCAO -> Estilo.ATENCAO
            BarraIlha.Ponto.CALMO -> ILHA_PONTO_CALMO
        })
        ui.removeCallbacks(tarefasIlha.gira)
        if (fila.size > 1 && homeNaFrente) ui.postDelayed(tarefasIlha.gira, BarraIlha.RODIZIO_MS)
    }
    aplicarIlha()
}

/** Ilha que cresce (como a Dynamic Island): por 5 s, embaixo da ilha, o que chegou (sem dica de teclas desde 01/12/2026). */
internal fun MainActivity.crescerIlha(e: BarraIlha.Evento) {
    val abre = botaoDoEvento(e) != null
    // Sem nada para abrir e com o texto inteiro já na pílula, a 2ª pílula só repetia a 1ª (foto da Sala 24/11/2026:
    // "Oftalmo Yoshi · 14:00" duas vezes). Ela fica para o texto cortado (…) e para o evento que abre algo.
    if (!abre && !ilhaCortada(e.texto)) return
    crescerIlhaTexto(e.texto, e.atencao)
}

/**
 * [texto] vai sair cortado (reticências) na pílula? Mede com a letra da pílula contra a largura máxima dela; chamado
 * antes de a pílula trocar de texto, por isso não dá para olhar o layout. Sem a pílula, conta como cortado.
 */
private fun MainActivity.ilhaCortada(texto: String): Boolean {
    val t = ilha.texto ?: return true
    val max = t.maxWidth.takeIf { it in 1 until Int.MAX_VALUE } ?: return true
    return t.paint.measureText(texto) > max - t.totalPaddingLeft - t.totalPaddingRight
}

internal fun MainActivity.crescerIlhaTexto(texto: String, atencao: Boolean) {
    val d = ilha.dica ?: return
    if (!homeNaFrente || !barraRecolhida) return
    d.tag = null
    d.text = texto
    d.setTextColor(if (atencao) Estilo.ATENCAO else Estilo.TEXTO)
    d.animate().cancel()
    if (semAnimacoes()) { d.alpha = 1f; d.translationY = 0f }
    else { d.translationY = -dp(6).toFloat(); d.animate().alpha(1f).translationY(0f).setDuration(br.paulo.tvlauncher.DesignTokens.MS_FAST).setInterpolator(Estilo.curva()).start() }
    ui.removeCallbacks(tarefasIlha.encolhe)
    ui.postDelayed(tarefasIlha.encolhe, BarraIlha.CRESCER_MS)
}

/**
 * O que a região viva da pílula fazia, uma vez só: a fila nova (e diferente da última dita) vira um anúncio do leitor de
 * tela. Fila vazia não anuncia (antes, a região viva lia a hora a cada minuto). Caça TalkBack lento, 02/12/2026.
 */
private fun MainActivity.anunciarIlha(pilula: View, desc: String?) {
    if (desc == null) { ilha.anunciada = null; return }
    // Com outro app na frente não diz nada e não marca como dito: a fila fica pendente para a volta ([anunciarIlhaPendente]).
    if (desc == ilha.anunciada || !homeNaFrente) return
    ilha.anunciada = desc
    pilula.announceForAccessibility(desc)
}

/**
 * Volta para a HOME (onResume): o que chegou na Ilha com outro app na frente não foi dito; diz agora a fila de agora, se
 * ela não é a última dita.
 */
internal fun MainActivity.anunciarIlhaPendente() {
    val pilula = ilha.pilula ?: return
    anunciarIlha(pilula, pilula.contentDescription?.toString())
}

/** Mostra o evento da vez (rodízio) na pílula; só mexe nas views quando ele muda. */
internal fun MainActivity.aplicarIlha() {
    val pilula = ilha.pilula ?: return
    val fila = ilha.fila
    val e = BarraIlha.naVez(fila, ilha.passo)
    ilha.contador?.let { c ->
        val t = BarraIlha.contador(fila, ilha.passo)
        if (c.text.toString() != t) c.text = t
        c.visibility = if (t.isEmpty()) View.GONE else View.VISIBLE
    }
    // Sem evento e sem alerta, o ponto cinza e o fio sobravam sozinhos ("• | 16:32", pente fino na Sala 30/11/2026):
    // a ilha fica só com a hora.
    // Os indicadores (gravando, não perturbe, visita, fone) moram no mesmo grupo: com algum ligado, o grupo fica.
    if (ilhaNoCanto()) { ilha.semEvento = e == null && BarraIlha.ponto(fila) == BarraIlha.Ponto.CALMO && ilha.indicadores.isEmpty(); mostrarGrupoDoEvento() }
    if (e == ilha.evento) return
    val mudouTipo = e?.tipo != ilha.evento?.tipo
    if (mudouTipo && capaPronta && !semAnimacoes()) {
        transicaoNaIlha(pilula.parent as? ViewGroup ?: pilula, android.transition.AutoTransition())
    }
    ilha.evento = e
    val extra = ilha.extra ?: return
    if (e == null) {
        extra.visibility = View.GONE
        ilha.barras?.tocando = false
    } else {
        if (ilhaNoCanto()) {
            // título em negrito (âmbar se pede atenção) e o detalhe fino e mais apagado
            val (titulo, detalhe) = BarraIlha.tituloEDetalhe(e.texto)
            val sb = android.text.SpannableStringBuilder(titulo)
            sb.setSpan(android.text.style.TypefaceSpan(br.paulo.tvlauncher.settings.Fontes.nunito(this, 600)), 0, sb.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sb.setSpan(android.text.style.ForegroundColorSpan(if (e.atencao) Estilo.ATENCAO else Estilo.TEXTO), 0, sb.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (detalhe.isNotEmpty()) {
                val ini = sb.length
                sb.append("  ").append(detalhe)
                sb.setSpan(android.text.style.ForegroundColorSpan(0xBFFFF3E6.toInt()), ini, sb.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            ilha.texto?.text = sb
        } else {
            ilha.texto?.text = e.texto
            ilha.texto?.setTextColor(if (e.atencao) Estilo.ATENCAO else Estilo.TEXTO)
        }
        val ic: Drawable? = when (e.tipo) {
            BarraIlha.Tipo.SEM_INTERNET -> IconeApp(IconeApp.Tipo.SEM_REDE, Estilo.ATENCAO)
            BarraIlha.Tipo.TIMER -> IconeApp(IconeApp.Tipo.TIMER)
            BarraIlha.Tipo.ALARME -> IconeLinha(IconeLinha.Tipo.DESPERTADOR)
            BarraIlha.Tipo.JOGO, BarraIlha.Tipo.LEMBRETE, BarraIlha.Tipo.RESUMO -> IconeApp(IconeApp.Tipo.TV)
            BarraIlha.Tipo.AGENDA -> IconeLinha(IconeLinha.Tipo.CALENDARIO)
            BarraIlha.Tipo.SERVICO_FORA -> IconeApp(IconeApp.Tipo.SEM_REDE, Estilo.ATENCAO)
            BarraIlha.Tipo.LEMBRETE_CASA, BarraIlha.Tipo.RECADO -> IconeLinha(IconeLinha.Tipo.RECADO)
            BarraIlha.Tipo.CONTAGEM -> IconeLinha(IconeLinha.Tipo.CALENDARIO)
            BarraIlha.Tipo.SOL -> IconeLinha(IconeLinha.Tipo.SOL)
            // A Sofy fala com o próprio rosto (a cara do recado), parado na pose final: na Ilha nada se mexe sozinho.
            BarraIlha.Tipo.SOFY -> br.paulo.tvlauncher.observer.SofyDrawable(this, ilha.sofy?.expression ?: br.paulo.tvlauncher.observer.SofyPolicy.Expression.ATTENTIVE)
            // Ícones provisórios: a arte do céu da noite é da thread Design.
            // Céu da noite: os 4 ícones de traço do estudo (24/11/2026), mesmo branco dos outros ícones da Ilha.
            BarraIlha.Tipo.CEU -> NightSkyGlyph(ilha.ceu?.second ?: br.paulo.tvlauncher.weather.NightSky.Kind.METEORS, android.graphics.Color.WHITE)
            else -> null
        }
        if (mudouTipo) { ilha.icone?.setImageDrawable(ic); ilha.icone?.visibility = if (ic != null) View.VISIBLE else View.GONE }
        ilha.barras?.visibility = if (e.tipo == BarraIlha.Tipo.TOCANDO) View.VISIBLE else View.GONE
        ilha.barras?.tocando = e.tipo == BarraIlha.Tipo.TOCANDO && e.tocando
        extra.visibility = View.VISIBLE
    }
    ilha.temp?.visibility = if (e != null || ilha.temp?.text.isNullOrEmpty() || ilhaNoCanto()) View.GONE else View.VISIBLE
    // No canto o ponto toma a cor do evento da vez (os de atenção seguem o semáforo, pintado em atualizarIlha)
    // Só pinta se a cor mudou: setColor redesenha sempre, e isto roda a cada leitura da ilha (03/12/2026).
    if (ilhaNoCanto() && BarraIlha.ponto(fila) == BarraIlha.Ponto.CALMO) (ilha.pontoView?.background as? GradientDrawable)?.let { g ->
        val cor = e?.let { BarraIlha.corDoPonto(it.tipo) }?.let { br.paulo.tvlauncher.settings.IconPalette.cor(it) } ?: ILHA_PONTO_CALMO
        if (g.color?.defaultColor != cor) g.setColor(cor)
    }
}

/** Ponto + evento + fio da ilha no canto: some com o foco na faixa de cima (a ilha mostra o detalhe) ou sem nada a dizer. */
private fun MainActivity.mostrarGrupoDoEvento() {
    val v = if (ilha.naFaixa || ilha.semEvento) View.GONE else View.VISIBLE
    val g = ilha.eventoGrupo?.takeIf { it.visibility != v } ?: return
    g.visibility = v
    ilha.pilula?.let { refazerIlhaDepois(it) }
}

/**
 * Uma transição por vez na faixa da ilha: a que ainda corre vai direto ao fim antes de a nova começar, e ao terminar a
 * faixa refaz a medida.
 * Porquê (Revisão na Sala, v481128, 01/12/2026): subindo da barra para a faixa com um alarme armado, três transições
 * se sobrepunham (abrir a faixa, foco, evento). O grupo do evento sumia, mas a ilha ficava com a largura de quando ele
 * aparecia: uma pílula larga e vazia, com a hora na ponta direita, até o próximo movimento do foco. O uiautomator
 * mostrou a pílula com 479 px e só a hora dentro.
 */
internal fun MainActivity.transicaoNaIlha(raiz: ViewGroup, t: android.transition.Transition) {
    android.transition.TransitionManager.endTransitions(raiz)
    t.setDuration(br.paulo.tvlauncher.DesignTokens.MS_FAST).setInterpolator(Estilo.curva())
    t.addListener(object : android.transition.TransitionListenerAdapter() {
        override fun onTransitionEnd(transition: android.transition.Transition) { raiz.requestLayout() }
        override fun onTransitionCancel(transition: android.transition.Transition) { raiz.requestLayout() }
    })
    android.transition.TransitionManager.beginDelayedTransition(raiz, t)
}

/** Depois de mudar o que aparece na ilha, a faixa dela mede de novo no quadro seguinte (fora de qualquer transição). */
private fun MainActivity.refazerIlhaDepois(pilula: View) {
    pilula.post { pilula.forceLayout(); (pilula.parent as? View)?.requestLayout() }
}

/** Ao acordar a TV (Ilha): a barra fica aberta por 4 s, para quem chega ver tudo, e recolhe se o foco está na cruz. */
internal fun MainActivity.abrirIlhaAoAcordar() {
    if (ilha.pilula == null || !homeNaFrente) return
    // Barra única: a pílula do canto já mostra o evento, a hora e o status; abrir a barra de cima punha as duas uma sobre a
    // outra ao acordar (Sala, 29/11/2026). A leitura nova das fontes segue valendo.
    if (ilhaNoCanto()) { filaApps.execute { runCatching { lerFontesIlha() }; ui.post { atualizarIlha() } }; return }
    recolherBarra(false)
    // Lê de novo agora (a Sofy da manhã só vale na janela das 6h ao meio-dia; a última leitura pode ser da noite).
    filaApps.execute { runCatching { lerFontesIlha() }; ui.post { atualizarIlha() } }
    ui.removeCallbacks(tarefasIlha.acordou)
    ui.postDelayed(tarefasIlha.acordou, BarraIlha.ACORDAR_ABERTA_MS)
}
