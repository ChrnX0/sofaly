package br.paulo.tvlauncher.home

import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import br.paulo.tvlauncher.ClockAge
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.MainActivity
import br.paulo.tvlauncher.home.HomeConstants.ILHA_PONTO_CALMO
import br.paulo.tvlauncher.home.HomeConstants.ILHA_VERMELHO
import br.paulo.tvlauncher.network.CasaHA
import br.paulo.tvlauncher.recolherBarra
import br.paulo.tvlauncher.resources.R

/**
 * O que a Ilha mostra a cada leitura: monta a fila de eventos (atualizarIlha), faz a ilha crescer com o que chegou,
 * anuncia ao leitor de tela, aplica o evento da vez na pílula e coordena as transições. Saiu de HomeIsland.kt na
 * refatoração G (08/12/2026), sem mudar comportamento; a montagem da Ilha e das asas fica lá.
 */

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
        pausadoRotulo = getString(R.string.ouv_pausado),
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
        if (ilha.passo != 0 && homeNaFrente) ui.postDelayed(tarefasIlha.gira, BarraIlha.CRESCER_MS)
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

/** Mostra o evento da vez (o mais importante, ou o que acabou de chegar) na pílula; só mexe nas views quando ele muda. */
internal fun MainActivity.aplicarIlha() {
    val pilula = ilha.pilula ?: return
    val fila = ilha.fila
    val e = BarraIlha.naVez(fila, ilha.passo)
    ilha.contador?.let { c ->
        val t = BarraIlha.mais(fila)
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
internal fun MainActivity.mostrarGrupoDoEvento() {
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
internal fun MainActivity.refazerIlhaDepois(pilula: View) {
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
