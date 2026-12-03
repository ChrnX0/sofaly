package br.paulo.tvlauncher

import android.graphics.Color
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import br.paulo.tvlauncher.family.Perfil
import br.paulo.tvlauncher.home.BarraIlha
import br.paulo.tvlauncher.home.CruzLogica
import br.paulo.tvlauncher.home.Grade
import br.paulo.tvlauncher.home.HomeCruz
import br.paulo.tvlauncher.home.SonsCruz
import br.paulo.tvlauncher.home.abrir
import br.paulo.tvlauncher.home.arteDoItem
import br.paulo.tvlauncher.home.vitrineDoItem
import br.paulo.tvlauncher.home.focarBotaoDaIlha
import br.paulo.tvlauncher.home.botaoDoEvento
import br.paulo.tvlauncher.home.deslizarArte
import br.paulo.tvlauncher.home.espelho
import br.paulo.tvlauncher.home.montarIlha
import br.paulo.tvlauncher.home.ilhaNoCanto
import br.paulo.tvlauncher.home.asaDeslize
import br.paulo.tvlauncher.home.vigiarTela
import br.paulo.tvlauncher.screensaver.RelogioTela
import br.paulo.tvlauncher.settings.Fontes

private const val WRAP = android.view.ViewGroup.LayoutParams.WRAP_CONTENT
private const val MATCH = android.view.ViewGroup.LayoutParams.MATCH_PARENT

/*
 * A montagem da cruz da HOME (refatoração G, frente A passo 7, 03/12/2026: saiu da MainActivity só mudando de arquivo):
 * a cruz com a barra única, recolher e mostrar a barra e o relógio com o clima ao lado. Extensões da MainActivity no
 * mesmo pacote.
 */

internal fun MainActivity.montarCruz(raiz: FrameLayout) {
    val prefs = getSharedPreferences(MainActivity.PREFS_CRUZ, android.content.Context.MODE_PRIVATE)
    br.paulo.tvlauncher.home.CrossRhythm.atual = br.paulo.tvlauncher.home.CrossRhythm.ler(this)   // espaçamento escolhido
    // Régua de estilo (22/11/2026): sem negrito; o nome do escolhido e o do mundo vão no peso leve (300).
    val c = HomeCruz(this, fonteUi, Fontes.nunito(this, 300))
    c.lembrados = CruzLogica.Categoria.entries.mapNotNull { k -> prefs.getString(k.id, null)?.let { k.id to it } }.toMap()
    // HOME refeita pelo Android (memória para um app grande) até 6 h depois de abrir algo: volta naquele item.
    c.ultimoAberto = prefs.getString(MainActivity.ULTIMO_ABERTO, null)
        ?.takeIf { System.currentTimeMillis() - prefs.getLong(MainActivity.ULTIMO_ABERTO_EM, 0L) in 0..MainActivity.ULTIMO_ABERTO_VALE_MS }
    c.aoAbrir = { cat, item ->   // cada categoria lembra o último escolhido; e a cruz, o último aberto
        prefs.edit().putString(cat.id, item).putString(MainActivity.ULTIMO_ABERTO, cat.id + "|" + item)
            .putLong(MainActivity.ULTIMO_ABERTO_EM, System.currentTimeMillis()).apply()
    }
    raiz.addView(c, 0, FrameLayout.LayoutParams(MATCH, MATCH))   // atrás da barra de cima (o véu não a escurece)
    // Widgets de outros apps (24/11/2026): vivos, na área livre entre a ilha e o nome do mundo; não pegam o foco. Só na
    // barra única (na cruz e na barra de categorias essa área tem ícones); a base acompanha a linha do mundo (grade de 2
    // linhas sobe a linha).
    camadaWidgets = null
    run {
        val w = br.paulo.tvlauncher.home.PluginWidgetsTv.Camada(this)
        raiz.addView(w, 1, br.paulo.tvlauncher.home.PluginWidgetsTv.lpCamada(this))
        camadaWidgets = w
        c.aoMudarBase = { base -> br.paulo.tvlauncher.home.PluginWidgetsTv.baixoDp = base; w.post { w.layoutParams = br.paulo.tvlauncher.home.PluginWidgetsTv.lpCamada(this) } }
    }
    cruz = c
    c.id = View.generateViewId()
    // A barra única (mundo ▲ ▼, cards ◀ ▶) é a HOME inteira (01/12/2026); cards com a arte de TV de cada app.
    c.opcoesFaixa = br.paulo.tvlauncher.home.StripHome.options(this)
    c.bannerDe = { item, pronto -> bannerDaFaixa(item, pronto) }
    c.aoMudar = { cat, item -> arteDoItem(item); vitrineDoItem(item) }
    // Proposta B dos cartões dos apps: a vitrine no alto à direita, acima da linha das categorias (AppShowcase).
    if (br.paulo.tvlauncher.home.AppChannels.mode(this) == br.paulo.tvlauncher.home.AppChannels.Mode.SHOWCASE)
        vitrine = br.paulo.tvlauncher.home.AppShowcase(this, fonteUi, Typeface.create(fonteUi, Typeface.BOLD)).also {
            raiz.addView(it, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.END).apply { topMargin = dp(80); marginEnd = dp(Grade.MARGEM) })   // embaixo da ilha; termina antes da linha dos mundos (~206 dp)
        }
    c.aoSom = { som, cat -> if (homeNaFrente) SonsCruz.tocar(this, som, cat) }   // voltando de um app (HOME), sem som
    c.aoSubirTopo = { repeticao ->
        run {
        // Só o ▲ que SAI da cruz para a barra arma a Central (▲ entre itens da cruz continua repetindo normalmente).
        // Visto na Sala (v464530): o foco só sai da cruz DEPOIS do dispatchKeyEvent, então o aviso vem daqui.
        // E só um ▲ NOVO no 1º item (repetição 0): segurar ▲ para subir a coluna chegava ao topo e abria a Central
        // sem querer (debug 20/11/2026).
        if (repeticao == 0) ilhaCimaDaCruz = true
        ui.post { bolinhaPerfil?.requestFocus() }   // ▲ no 1º item: o perfil, 1º da barra
        }
    }
    c.aoPasso = { t -> deslizarArte(t) }
    raizCruz = raiz
    vigiarTela()
    montarBarraCruz(raiz, c)
}

/**
 * Monta a barra de cima da HOME: a Ilha (a única desde 01/12/2026; Recua, Leve, Relógio, Cápsulas e Vidro foram
 * apagados). Com a cruz em foco a barra recolhe; o foco subindo para ela a traz de volta. As views somem só por
 * alpha (continuam focáveis: o ▲ precisa achá-las).
 */
internal fun MainActivity.montarBarraCruz(raiz: FrameLayout, c: HomeCruz) {
    val topo = topoRaiz as? ViewGroup ?: return
    // ▼ em qualquer item da barra volta para a cruz (ela ocupa a tela inteira: a busca de foco "para baixo" não a acha).
    fun descer(v: View) {
        if (v.isFocusable) v.nextFocusDownId = c.id
        if (v is ViewGroup) for (i in 0 until v.childCount) descer(v.getChildAt(i))
    }
    descer(topo)
    BarraIlha.agora = null   // a tela refeita: o MCP não fica com a fila velha
    montarIlha(raiz, topo)
    window.decorView.viewTreeObserver.addOnGlobalFocusChangeListener { velho, novo ->
        if (novo == null || todosAbertos) return@addOnGlobalFocusChangeListener
        // Ilha (19/11/2026): ▲ saindo da cruz vai direto ao botão do evento que a pílula mostrava (pausar, cancelar o
        // timer, Diagnóstico), como a Central da Apple TV abre na aba do que está ativo.
        if (velho === c && novo !== c) {
            botaoDoEvento(ilhaEvento)?.takeIf { it !== novo && it.visibility == View.VISIBLE && it.isFocusable }?.let { b -> b.post { focarBotaoDaIlha(b) } }
        }
        recolherBarra(novo === c)
    }
    recolherBarra(true, animar = false)
}

internal fun MainActivity.recolherBarra(recolher: Boolean, animar: Boolean = true) {
    val topo = topoRaiz as? ViewGroup ?: return
    if (recolher == barraRecolhida && animar) return
    barraRecolhida = recolher
    val d = if (animar) 220L else 0L
    // Leitor de tela (pente fino 19/11/2026): o que está apagado sai da árvore de acessibilidade; antes ele lia
    // "Perfil", "Buscar" e a hora duas vezes com a barra recolhida. O foco do controle não muda com isto.
    // sim = YES em vez de AUTO: a pílula da ilha não tem mais live region (caça TalkBack, 02/12/2026), e em AUTO ela
    // sumia da árvore do leitor quando não é focável (fila vazia), levando junto a hora que ela fala.
    fun leitor(v: View?, visivel: Boolean, sim: Boolean = false) {
        v?.importantForAccessibility = if (!visivel) View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            else if (sim) View.IMPORTANT_FOR_ACCESSIBILITY_YES else View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
    }
    fun mexer(v: View) {
        leitor(v, !recolher)
        // Ilha com asas (barra única): as asas entram e saem de trás da ilha do centro, para os lados (Paulo, 30/11/2026).
        val asa = if (ilhaNoCanto()) asaDeslize(v) else 0f
        v.animate().alpha(if (!recolher) 1f else 0f)
            .translationY(if (recolher && asa == 0f) -dp(24).toFloat() else 0f)
            .translationX(if (recolher) asa else 0f).setDuration(d).start()
    }
    // Na Ilha o que toca está na pílula do centro: a cápsula "Tocando agora" recolhe com as outras.
    for (i in 0 until topo.childCount) mexer(topo.getChildAt(i))
    leitor(ilhaPilula, recolher || ilhaNoCanto(), sim = true)   // com asas, a ilha fica sempre à vista
    // Ilha: recolhida = só a pílula; aberta = a barra de sempre com o véu atrás (a pílula dá lugar à hora dela).
    if (!recolher) { ui.removeCallbacks(tarefaIlhaEncolhe); ilhaDica?.animate()?.cancel(); ilhaDica?.alpha = 0f }
    // Barra única: a ilha não sai do centro nem some; as asas completam a faixa em volta dela.
    if (ilhaNoCanto()) ilhaPilula?.animate()?.alpha(1f)?.translationY(0f)?.setDuration(d)?.start()
    else ilhaPilula?.animate()?.alpha(if (recolher) 1f else 0f)?.translationY(if (recolher) 0f else -dp(16).toFloat())?.setDuration(d)?.start()
    ilhaVeu?.animate()?.alpha(if (recolher) 0f else 1f)?.setDuration(d)?.start()
    // Os cards moram no pé da tela: descer 34 dp os cortaria (visto na Sala, v478734), então a barra única não desce.
}

/** Relógio grande do descanso (HomeAmbient): hora, data por extenso e o tempo de agora (espelha a pílula do clima). */
internal fun MainActivity.montarRelogioCruz(): View = LinearLayout(this).apply {
    // Enfeite para o leitor de tela: a hora ele lê na Ilha, e o descanso já se anuncia (cruz_ambiente). Assim o tique
    // do minuto não vira aviso de mudança com a TV parada (caça TalkBack lento, 02/12/2026).
    br.paulo.tvlauncher.home.ReaderQuiet.decorative(this)
    orientation = LinearLayout.VERTICAL
    gravity = Gravity.END
    val sombra = 0x99000000.toInt()
    addView(RelogioTela(this@montarRelogioCruz, data = false).apply {
        format12Hour = "HH:mm"; format24Hour = "HH:mm"
        // 44 sp (era 72): o relógio do canto não pode gritar mais que o item em foco da cruz (32 sp); crítica 19/11/2026
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 44f)
        setTextColor(Color.WHITE)
        typeface = Typeface.create(fonteUi, Typeface.NORMAL)
        letterSpacing = -0.02f
        includeFontPadding = false
        setShadowLayer(dp(10).toFloat(), 0f, 0f, sombra)
        maxLines = 1
    // WRAP explícito (24/11/2026): sem ele a coluna vertical dava ao relógio a largura da data, e uma data curta
    // ("M01 1, Thu" no klingon, sem dados do ICU) quebrava o "00 : 00" em duas linhas.
    }, LinearLayout.LayoutParams(WRAP, WRAP))
    val padrao = android.text.format.DateFormat.getBestDateTimePattern(resources.configuration.locales[0], "EEEEdMMMM")
    addView(RelogioTela(this@montarRelogioCruz, data = true).apply {
        format12Hour = padrao; format24Hour = padrao
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
        setTextColor(Color.WHITE)
        typeface = Typeface.create(fonteUi, Typeface.BOLD)
        setShadowLayer(dp(8).toFloat(), 0f, 0f, sombra)
    }, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(6) })
    val clima = texto(18f, textoClaro, fonteUi).apply { setShadowLayer(dp(8).toFloat(), 0f, 0f, sombra); maxLines = 1 }
    fun copiar() { clima.text = listOf(txtTemp.text, txtChuva.text).filter { it.isNotBlank() && it != "…" }.joinToString(" · ") }
    txtTemp.addTextChangedListener(espelho { copiar() })
    txtChuva.addTextChangedListener(espelho { copiar() })
    copiar()
    addView(clima, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(2) })
}
