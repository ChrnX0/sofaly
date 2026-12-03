package br.paulo.tvlauncher.screensaver

import android.animation.LayoutTransition
import android.content.Context
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextClock
import android.widget.TextView
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.TocandoAgoraTv
import br.paulo.tvlauncher.home.BarraIlha
import br.paulo.tvlauncher.resources.R

/**
 * O descanso "igual à ilha" (02/12/2026, Paulo: "o descanso de tela funcionando igual a ilha seria já um espetáculo").
 * Um elemento só, que mostra o que importa agora com a fila da [BarraIlha] (ordem, rodízio, ponto âmbar), nos cinco
 * jeitos que o Paulo aprovou nas folhas de 02/12 (design/descanso-ilha/folha-ab1..ac2.png): [SleepingLook.Island].
 *
 * O tempo fica SEMPRE à vista (Paulo: "só senti falta de uma coisa... clima. o tempo agora e possibilidade de chuva"):
 * ícone, temperatura e a chance de chuva (só quando há chuva por vir, no modo de [br.paulo.tvlauncher.weather.RainChance]),
 * no fim da pílula/cápsula ou na linha sob a hora (jeitos com cartão), mesmo quando a ilha mostra outra coisa.
 *
 * Só monta e troca o que aparece; quem lê as fontes ([SleepingIsland.ler]) e o tempo é a [SleepingHome].
 */
class SleepingIslandLayout(
    private val ctx: Context,
    val estilo: SleepingLook.Island,
    private val fina: Typeface,
    private val leve: Typeface,
    private val movimento: Boolean,
) {
    private val d = ctx.resources.displayMetrics.density
    private fun dp(v: Int) = (v * d + 0.5f).toInt()
    private val suave = Estilo.TEXTO_2
    private val azulChuva = 0xD98EC5FF.toInt()

    /** Vai inteira dentro da camadaInfo do descanso: anda junto contra marcar a tela. */
    val view = FrameLayout(ctx)

    private var fila: List<BarraIlha.Evento> = emptyList()
    private var midia: TocandoAgoraTv.Pilula? = null
    private var passo = 0

    // ---- peças
    private val hora = TextClock(ctx).apply {
        // 12 ou 24 h pela escolha do dono em Aparência (ClockStyle), como a hora do Clássico (SleepingClock): os dois
        // formatos recebem o mesmo. Antes o TextClock escolhia pelo Android e a hora grande dizia "15:40" ao lado de
        // "Despertador · hoje 7:00 AM" na pílula (caça r26).
        val f = if (br.paulo.tvlauncher.settings.ClockStyle.uses24(ctx)) "H:mm" else "h:mm"
        format12Hour = f; format24Hour = f
        tamanho(this, if (estilo == SleepingLook.Island.CAPSULE) 76f else 100f)
        typeface = fina; setTextColor(Estilo.TEXTO); includeFontPadding = false; letterSpacing = -0.02f
        if (estilo != SleepingLook.Island.CAPSULE) sombra(this)
    }
    private val ponto = View(ctx).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL } }
    private val capa = ImageView(ctx).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP; visibility = View.GONE
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, o: Outline) = o.setRoundRect(0, 0, v.width, v.height, 6 * d)
        }
        clipToOutline = true
    }
    private val data = TextClock(ctx).apply {
        format12Hour = ctx.getString(R.string.fmt_data_longa); format24Hour = ctx.getString(R.string.fmt_data_longa)
        setTextColor(Estilo.TEXTO); typeface = leve; maxLines = 1
    }
    /** O evento da vez: título em negrito e o detalhe mais claro, numa linha. */
    private val evento = TextView(ctx).apply {
        setTextColor(Estilo.TEXTO); maxLines = 1; ellipsize = TextUtils.TruncateAt.END; maxWidth = dp(480); visibility = View.GONE
    }
    private val contador = TextView(ctx).apply {
        tamanho(this, 18f); setTextColor(suave); visibility = View.GONE
        background = Estilo.fundo(ctx, 0x26FFFFFF, 5)
        setPaddingRelative(dp(6), dp(1), dp(6), dp(1))
    }
    private val fio = View(ctx).apply { setBackgroundColor(0x38FFFFFF) }
    /** O tempo: ícone, temperatura e a chance de chuva. Sempre à vista (some só sem dado nenhum). */
    private val clima = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; visibility = View.GONE }

    // ---- jeitos com cartão (AC1/AC2)
    private val cartao = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; visibility = View.GONE
        background = vidro(15); setPaddingRelative(dp(16), dp(12), dp(18), dp(12))
    }
    private val cartaoCapa = ImageView(ctx).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, o: Outline) = o.setRoundRect(0, 0, v.width, v.height, 9 * d)
        }
        clipToOutline = true
    }
    private val cartaoPonto = View(ctx).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL } }
    private val cartaoRotulo = TextView(ctx).apply {
        tamanho(this, 18f); setTextColor(suave); typeface = Estilo.fonte(700); isAllCaps = true; letterSpacing = 0.06f; maxLines = 1
    }
    private val cartaoTitulo = TextView(ctx).apply {
        tamanho(this, 24f); setTextColor(Estilo.TEXTO); typeface = Estilo.fonte(800); maxLines = 1; ellipsize = TextUtils.TruncateAt.END
    }
    private val cartaoDetalhe = TextView(ctx).apply {
        tamanho(this, 18f); setTextColor(suave); maxLines = 1; ellipsize = TextUtils.TruncateAt.END
    }

    init { montar() }

    private fun montar() {
        val semCartao = estilo == SleepingLook.Island.CORNER || estilo == SleepingLook.Island.CENTER
        val margem = FrameLayout.LayoutParams(-2, -2)
        when (estilo) {
            SleepingLook.Island.CORNER, SleepingLook.Island.CENTER -> {
                val centro = estilo == SleepingLook.Island.CENTER
                val col = coluna(if (centro) Gravity.CENTER_HORIZONTAL else Gravity.START)
                col.addView(hora, LinearLayout.LayoutParams(-2, -2).apply { if (!centro) marginStart = dp(6) })
                col.addView(pilula(), LinearLayout.LayoutParams(-2, dp(46)).apply { topMargin = dp(14); gravity = if (centro) Gravity.CENTER_HORIZONTAL else Gravity.START })
                view.addView(col, margem.apply {
                    gravity = if (centro) Gravity.TOP or Gravity.CENTER_HORIZONTAL else Gravity.TOP or Gravity.START
                    topMargin = dp(if (centro) 36 else 32); marginStart = dp(42); marginEnd = dp(42)
                })
            }
            SleepingLook.Island.CAPSULE -> view.addView(capsula(), margem.apply {
                gravity = Gravity.TOP or Gravity.START; topMargin = dp(32); marginStart = dp(42); marginEnd = dp(42)
            })
            SleepingLook.Island.CARD_BELOW, SleepingLook.Island.CARD_BESIDE -> {
                montarCartao()
                val col = coluna(Gravity.START)
                col.addView(hora, LinearLayout.LayoutParams(-2, -2))
                col.addView(linhaCalma(), LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(8) })
                if (estilo == SleepingLook.Island.CARD_BELOW) {
                    col.addView(cartao, LinearLayout.LayoutParams(dp(400), -2).apply { topMargin = dp(18) })
                    view.addView(col, margem.apply { gravity = Gravity.TOP or Gravity.START; topMargin = dp(32); marginStart = dp(48) })
                } else {
                    val lado = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.TOP }
                    lado.addView(col, LinearLayout.LayoutParams(-2, -2))
                    lado.addView(cartao, LinearLayout.LayoutParams(dp(380), -2).apply { marginStart = dp(40); topMargin = dp(16) })
                    view.addView(lado, margem.apply { gravity = Gravity.TOP or Gravity.START; topMargin = dp(32); marginStart = dp(48); marginEnd = dp(48) })
                }
            }
            SleepingLook.Island.CLASSIC -> Unit   // o Clássico não usa esta classe
        }
        if (semCartao) tamanho(evento, 18f)
        mostrar()
    }

    private fun coluna(g: Int) = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL; gravity = g
        if (movimento) layoutTransition = LayoutTransition().apply { enableTransitionType(LayoutTransition.CHANGING) }
    }

    /** AB1/AB2: ponto · [capa] · evento (ou a data, calma) · 1/3 · fio · tempo. Cresce igual dos dois lados no centro. */
    private fun pilula() = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        background = vidro(22); setPaddingRelative(dp(14), 0, dp(18), 0)
        if (movimento) layoutTransition = LayoutTransition().apply { enableTransitionType(LayoutTransition.CHANGING) }
        tamanho(data, 18f)
        addView(ponto, LinearLayout.LayoutParams(dp(8), dp(8)).apply { marginEnd = dp(10) })
        addView(capa, LinearLayout.LayoutParams(dp(28), dp(28)).apply { marginEnd = dp(10) })
        addView(evento, eventoCede())
        addView(data, LinearLayout.LayoutParams(-2, -2))
        addView(contador, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(10) })
        addView(fio, LinearLayout.LayoutParams(dp(1), dp(22)).apply { marginStart = dp(14); marginEnd = dp(12) })
        addView(clima, LinearLayout.LayoutParams(-2, -2))
    }

    /** AB3: a hora dentro de uma cápsula grande; ao lado, o evento (ou a data) em duas linhas e o tempo no fim. */
    private fun capsula() = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        background = vidro(56); setPaddingRelative(dp(30), dp(10), dp(30), dp(10)); minimumHeight = dp(112)
        if (movimento) layoutTransition = LayoutTransition().apply { enableTransitionType(LayoutTransition.CHANGING) }
        addView(hora, LinearLayout.LayoutParams(-2, -2))
        addView(View(ctx).apply { setBackgroundColor(0x38FFFFFF) }, LinearLayout.LayoutParams(dp(1), dp(56)).apply { marginStart = dp(18); marginEnd = dp(16) })
        addView(ponto, LinearLayout.LayoutParams(dp(8), dp(8)).apply { marginEnd = dp(10) })
        addView(capa, LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(12) })
        tamanho(evento, 20f); evento.maxLines = 2; evento.maxWidth = dp(360)
        tamanho(data, 20f)
        addView(evento, eventoCede())
        addView(data, LinearLayout.LayoutParams(-2, -2))
        addView(contador, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(10) })
        addView(fio, LinearLayout.LayoutParams(dp(1), dp(40)).apply { marginStart = dp(16); marginEnd = dp(14) })
        addView(clima, LinearLayout.LayoutParams(-2, -2))
    }

    /**
     * O evento é quem cede quando a linha não cabe (título longo + capa + contador): numa linha wrap_content, peso 1 faz a
     * linha tirar do evento o que passou da tela (ele corta com "…"); cabendo, fica do tamanho do texto. Largura
     * WRAP_CONTENT, não 0: com 0 a TextView se acha de largura fixa e, ao trocar de texto no rodízio, não pede medida nova
     * (o texto mais longo saía cortado na largura do anterior). Antes o tempo, o último da linha, era o espremido ou
     * cortado, contra o "SEMPRE à vista" (caça r26).
     */
    private fun eventoCede() = LinearLayout.LayoutParams(-2, -2, 1f)

    /** AC1/AC2: sob a hora, a linha calma de sempre: ponto · data · tempo (o tempo nunca sai da tela). */
    private fun linhaCalma() = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        tamanho(data, 20f); sombra(data)
        addView(ponto, LinearLayout.LayoutParams(dp(8), dp(8)).apply { marginStart = dp(4); marginEnd = dp(10) })
        addView(data, LinearLayout.LayoutParams(-2, -2))
        addView(fio, LinearLayout.LayoutParams(dp(1), dp(20)).apply { marginStart = dp(14); marginEnd = dp(12) })
        addView(clima, LinearLayout.LayoutParams(-2, -2))
    }

    private fun montarCartao() {
        cartao.addView(cartaoCapa, LinearLayout.LayoutParams(dp(60), dp(60)).apply { marginEnd = dp(14) })
        cartao.addView(cartaoPonto, LinearLayout.LayoutParams(dp(12), dp(12)).apply { marginStart = dp(4); marginEnd = dp(16) })
        cartao.addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            addView(cartaoRotulo, LinearLayout.LayoutParams(-2, -2))
            addView(cartaoTitulo, LinearLayout.LayoutParams(-2, -2))
            addView(cartaoDetalhe, LinearLayout.LayoutParams(-2, -2))
        }, LinearLayout.LayoutParams(0, -2, 1f))
    }

    // ------------------------------------------------------------------ dados

    /** O tempo agora. [icone] já pronto (IconesClima); [chuva] = texto da chance, null sem chuva por vir. */
    fun clima(icone: View?, temp: String?, chuva: String?) {
        clima.removeAllViews()
        if (temp == null) { clima.visibility = View.GONE; fio.visibility = View.GONE; return }
        val grande = estilo == SleepingLook.Island.CAPSULE
        icone?.let { clima.addView(it, LinearLayout.LayoutParams(dp(if (grande) 32 else 26), dp(if (grande) 32 else 26)).apply { marginEnd = dp(6) }) }
        clima.addView(TextView(ctx).apply {
            text = temp; tamanho(this, if (grande) 22f else if (estilo == SleepingLook.Island.CORNER || estilo == SleepingLook.Island.CENTER) 18f else 20f)
            setTextColor(Estilo.TEXTO); typeface = leve; if (!dentroDeVidro()) sombra(this)
        }, LinearLayout.LayoutParams(-2, -2))
        chuva?.let { c ->
            clima.addView(TextView(ctx).apply {
                text = "☂ $c"; tamanho(this, if (grande) 20f else 18f); setTextColor(azulChuva); typeface = leve; maxLines = 1
                if (!dentroDeVidro()) sombra(this)
            }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(10) })
        }
        clima.visibility = View.VISIBLE; fio.visibility = View.VISIBLE
    }

    /**
     * Uma leitura nova das fontes: a fila muda sem pular o que está na tela ([BarraIlha.passoDepois]), mas o que CHEGOU
     * (campainha, lembrete, agenda... [BarraIlha.chegou]) vai para a tela na hora, como na Ilha da HOME. Antes a campainha
     * esperava o rodízio passar pelo que estava na tela (caça r26). Devolve true quando algo chegou (o descanso reinicia o
     * rodízio para ele ficar os 6 s inteiros).
     */
    private var jaLeu = false

    fun fila(l: SleepingIsland.Leitura): Boolean {
        val nova = BarraIlha.fila(l.estado)
        val antes = BarraIlha.naVez(fila, passo)
        val mudou = !BarraIlha.mesmaEstrutura(fila, nova) || fila.map { it.texto } != nova.map { it.texto } || midia?.capa !== l.midia?.capa
        // A primeira leitura não é "chegada": começa pelo mais importante (o começo da fila). Fila vazia depois dela é
        // ilha parada, e o que chega nela é chegada (como na HOME): conta por [jaLeu], não por fila vazia.
        val novo = if (!jaLeu) null else BarraIlha.chegou(fila, nova)
        jaLeu = true
        passo = BarraIlha.passoDepois(novo ?: antes, nova)
        fila = nova; midia = l.midia
        if (mudou) mostrar()
        return novo != null
    }

    /** O rodízio ([BarraIlha.RODIZIO_MS]) e as teclas ↑/↓ ([direcao] -1 volta): só anda com dois ou mais na fila. */
    fun girar(direcao: Int = 1) {
        if (fila.size < 2) return
        passo += if (direcao < 0) -1 else 1
        mostrar(animar = true)
    }

    /** Para os testes de tela: o que está escrito agora. */
    val textoNaVez: String get() = BarraIlha.naVez(fila, passo)?.texto.orEmpty()

    private fun mostrar(animar: Boolean = false) {
        val e = BarraIlha.naVez(fila, passo)
        val cor = when (BarraIlha.ponto(fila)) { BarraIlha.Ponto.CALMO -> 0x8CFFFFFF.toInt(); else -> Estilo.ATENCAO }
        (ponto.background as GradientDrawable).setColor(if (e != null && e.atencao) Estilo.ATENCAO else cor)
        val capaDaVez = midia?.capa?.takeIf { e?.tipo == BarraIlha.Tipo.TOCANDO }
        val temCartao = estilo == SleepingLook.Island.CARD_BELOW || estilo == SleepingLook.Island.CARD_BESIDE
        if (temCartao) {
            if (e == null) { cartao.visibility = View.GONE; return }
            val (t, det) = BarraIlha.tituloEDetalhe(e.texto)
            cartaoCapa.setImageBitmap(capaDaVez); cartaoCapa.visibility = if (capaDaVez != null) View.VISIBLE else View.GONE
            (cartaoPonto.background as GradientDrawable).setColor(if (e.atencao) Estilo.ATENCAO else 0xB3FFFFFF.toInt())
            cartaoPonto.visibility = if (capaDaVez != null) View.GONE else View.VISIBLE
            // O rótulo só diz o que é quando o título não diz (a música); o "1/2" solto em cima do título parecia um erro na foto.
            val rotulo = if (e.tipo == BarraIlha.Tipo.TOCANDO) ctx.getString(R.string.extras_tocando) else ""
            cartaoRotulo.text = rotulo; cartaoRotulo.visibility = if (rotulo.isEmpty()) View.GONE else View.VISIBLE
            cartaoTitulo.text = t
            cartaoDetalhe.text = det; cartaoDetalhe.visibility = if (det.isEmpty()) View.GONE else View.VISIBLE
            cartao.contentDescription = e.texto
            cartao.visibility = View.VISIBLE
            if (animar && movimento) { cartao.alpha = 0f; cartao.animate().alpha(1f).setDuration(260).start() }
            return
        }
        if (e == null) {
            evento.visibility = View.GONE; capa.visibility = View.GONE; contador.visibility = View.GONE
            data.visibility = View.VISIBLE
            return
        }
        val (t, det) = BarraIlha.tituloEDetalhe(e.texto)
        val s = SpannableStringBuilder(t).apply { setSpan(StyleSpan(Typeface.BOLD), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
        if (det.isNotEmpty()) {
            val sep = if (estilo == SleepingLook.Island.CAPSULE) "\n" else "  ·  "
            val ini = s.length
            s.append(sep).append(det)
            s.setSpan(ForegroundColorSpan(suave), ini, s.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        evento.text = s; evento.contentDescription = e.texto
        evento.visibility = View.VISIBLE; data.visibility = View.GONE
        capa.setImageBitmap(capaDaVez); capa.visibility = if (capaDaVez != null) View.VISIBLE else View.GONE
        val n = BarraIlha.contador(fila, passo)
        contador.text = n; contador.visibility = if (n.isEmpty()) View.GONE else View.VISIBLE
        if (animar && movimento) { evento.alpha = 0f; evento.animate().alpha(1f).setDuration(260).start() }
    }

    // ------------------------------------------------------------------ utilidades

    private fun dentroDeVidro() = estilo != SleepingLook.Island.CARD_BELOW && estilo != SleepingLook.Island.CARD_BESIDE

    /** O vidro do sistema (a mesma tinta e o mesmo fio de alto contraste do Estilo), no raio de cada jeito. */
    private fun vidro(raioDp: Int) = Estilo.fundo(ctx, Estilo.vidroTinta(), raioDp, if (Estilo.altoContraste) Estilo.VIDRO_BORDA else 0)

    /** Em sp (o setter de textSize já é em sp). */
    private fun tamanho(t: TextView, sp: Float) { t.textSize = sp }
    private fun sombra(t: TextView) = t.setShadowLayer(10 * d, 0f, 1 * d, 0x59000000)
}
