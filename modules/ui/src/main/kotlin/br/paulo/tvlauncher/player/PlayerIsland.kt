package br.paulo.tvlauncher.player

import br.paulo.tvlauncher.home.listenWhileAttached

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.View
import android.view.ViewTreeObserver
import android.widget.LinearLayout
import android.widget.TextClock
import android.widget.TextView
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.home.BarraIlha
import br.paulo.tvlauncher.screensaver.SleepingIsland
import br.paulo.tvlauncher.settings.ClockStyle
import br.paulo.tvlauncher.settings.Extras

/**
 * A Ilha nos vídeos (03/12/2026, frente "a ideia da ilha em outros lugares", depois do descanso): quando a barra do
 * player aparece (OK, pausa, ◀ ▶), uma pílula de vidro no alto, no centro, mostra a hora e a fila da casa (campainha,
 * alarme, lembrete, jogo, recado, aniversário...) com o mesmo rodízio da [BarraIlha]. Some junto com a barra: nunca fica
 * sozinha por cima do filme.
 *
 * Referências (Mobbin, 03/12): os controles do vídeo aparecem com um toque e o alto ganha peças pequenas de vidro
 * (WHOOP, YouTube); o Apple TV mostra a hora no painel de informação. Aqui a peça é a mesma pílula da Ilha da HOME e do
 * descanso, para a casa inteira falar a mesma língua. A ilha parada mostra só a hora (regra da HOME, #736).
 *
 * Fica de fora o "tocando agora": no player, o que toca é o próprio vídeo ([filaDoPlayer]). Opção em Aparência
 * ([ligado], ligada de fábrica: só aparece junto com a barra que a pessoa chamou).
 *
 * [lerFontes] = false nos testes de tela: a fila vem só de [fila], sem a leitura real (vazia no Robolectric) apagar a do teste.
 * [fonte] é a leitura da fila da casa (fora da thread da tela); os testes trocam por uma conhecida.
 */
class PlayerIsland(
    private val ctx: Context,
    private val lerFontes: Boolean = true,
    private val fonte: (Context) -> BarraIlha.Estado? = { SleepingIsland.ler(it, comMidia = false).estado },
) {
    private val d = ctx.resources.displayMetrics.density
    private fun dp(v: Int) = (v * d + 0.5f).toInt()
    private val ui = Handler(Looper.getMainLooper())

    private var fila: List<BarraIlha.Evento> = emptyList()
    private var passo = 0
    private var visivel = false

    /** Até onde a pílula acende: 1 nos vídeos; menos no véu escuro do rádio, para o quarto continuar escuro. */
    var brilho = 1f

    private val hora = TextClock(ctx).apply {
        val p = ClockStyle.pattern(ctx)
        format12Hour = p; format24Hour = p
        textSize = Estilo.Papel.CORPO.sp; typeface = Estilo.fonte(700); setTextColor(Estilo.TEXTO); maxLines = 1
    }
    private val fio = View(ctx).apply { setBackgroundColor(0x38FFFFFF); visibility = View.GONE }
    private val ponto = View(ctx).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL }; visibility = View.GONE }
    private val evento = TextView(ctx).apply {
        textSize = Estilo.Leitura.ITEM_DETALHE; typeface = Estilo.fonte(400); setTextColor(Estilo.TEXTO); maxLines = 1; ellipsize = TextUtils.TruncateAt.END; maxWidth = dp(520)
        visibility = View.GONE
    }

    /** A pílula: hora · fio · ponto · evento. Vai no alto, no centro, da tela do player. */
    val view = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        background = Estilo.fundo(ctx, Estilo.vidroTinta(), 22, if (Estilo.altoContraste) Estilo.VIDRO_BORDA else 0)
        setPaddingRelative(dp(18), 0, dp(18), 0); minimumHeight = dp(44)
        addView(hora, LinearLayout.LayoutParams(-2, -2))
        addView(fio, LinearLayout.LayoutParams(dp(1), dp(20)).apply { marginStart = dp(14); marginEnd = dp(14) })
        addView(ponto, LinearLayout.LayoutParams(dp(8), dp(8)).apply { marginEnd = dp(10) })
        addView(evento, LinearLayout.LayoutParams(-2, -2))
        visibility = View.GONE
    }

    /**
     * Segue a barra do player: aparece quando ela aparece e some quando ela some. A barra muda de visível em vários
     * lugares de cada player; ouvir o layout dela pega todos sem mexer em cada um (uma troca de GONE/VISIBLE pede layout).
     */
    fun seguir(barra: View) {
        if (!ligado(ctx)) return
        val ouvinte = ViewTreeObserver.OnGlobalLayoutListener { ajustar(barra.visibility == View.VISIBLE && barra.isAttachedToWindow) }
        barra.listenWhileAttached(layout = ouvinte)   // sai da janela junto com a barra (WindowListeners)
        barra.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {}
            override fun onViewDetachedFromWindow(v: View) { soltar() }
        })
    }

    /** Para tudo (o player saiu). */
    fun soltar() { ui.removeCallbacks(ler); ui.removeCallbacks(girar); visivel = false }

    private fun ajustar(mostrar: Boolean) {
        if (mostrar == visivel) return
        visivel = mostrar
        if (mostrar) {
            view.visibility = View.VISIBLE
            view.alpha = 0f; view.animate().alpha(brilho).setDuration(180).start()
            ui.removeCallbacks(ler); if (lerFontes) ui.post(ler)
            ui.removeCallbacks(girar); ui.postDelayed(girar, BarraIlha.RODIZIO_MS)
        } else {
            ui.removeCallbacks(ler); ui.removeCallbacks(girar)
            view.animate().alpha(0f).setDuration(140).withEndAction { if (!visivel) view.visibility = View.GONE }.start()
        }
    }

    /**
     * Lê a fila e lê de novo a cada [RELER_MS] enquanto a ilha aparece (caça r31): o véu do rádio fica a noite toda, e as
     * janelas de tempo (campainha de 3 min, lembrete, agenda), o "hoje/amanhã" do alarme e o que chegou depois só valem
     * relidos. [ajustar] (sumiu) e [soltar] param o ciclo.
     */
    private val ler: Runnable = object : Runnable {
        override fun run() {
            if (!visivel) return
            Fundo.rodar("player-ilha") {
                val e = runCatching { fonte(ctx) }.getOrNull() ?: return@rodar
                ui.post { if (visivel) fila(filaDoPlayer(e)) }
            }
            ui.postDelayed(this, RELER_MS)
        }
    }

    private val girar = object : Runnable {
        override fun run() {
            if (!visivel) return
            if (fila.size > 1) { passo++; mostrar(animar = true) }
            ui.postDelayed(this, BarraIlha.RODIZIO_MS)
        }
    }

    /** Uma leitura nova: a fila muda sem pular o que está na tela ([BarraIlha.passoDepois]). Pública para os testes. */
    fun fila(nova: List<BarraIlha.Evento>) {
        val antes = BarraIlha.naVez(fila, passo)
        val novoPasso = BarraIlha.passoDepois(antes, nova)
        // A releitura de cada minuto quase sempre traz a mesma fila: sem mudança, a tela não é redesenhada (03/12/2026).
        if (nova == fila && novoPasso == passo) return
        passo = novoPasso
        fila = nova
        mostrar()
    }

    /** Para os testes de tela: o que está escrito agora (vazio = só a hora). */
    val textoNaVez: String get() = BarraIlha.naVez(fila, passo)?.texto.orEmpty()

    private fun mostrar(animar: Boolean = false) {
        val e = BarraIlha.naVez(fila, passo)
        if (e == null) {
            fio.visibility = View.GONE; ponto.visibility = View.GONE; evento.visibility = View.GONE
            view.contentDescription = null
            return
        }
        val calmo = BarraIlha.ponto(fila) == BarraIlha.Ponto.CALMO
        (ponto.background as GradientDrawable).setColor(if (e.atencao || !calmo) Estilo.ATENCAO else 0x8CFFFFFF.toInt())
        val (t, det) = BarraIlha.tituloEDetalhe(e.texto)
        val s = SpannableStringBuilder(t).apply { setSpan(StyleSpan(Typeface.BOLD), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
        if (det.isNotEmpty()) {
            val ini = s.length
            s.append("  ·  ").append(det)
            s.setSpan(ForegroundColorSpan(Estilo.TEXTO_2), ini, s.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        evento.text = s
        fio.visibility = View.VISIBLE; ponto.visibility = View.VISIBLE; evento.visibility = View.VISIBLE
        view.contentDescription = e.texto
        if (animar) { evento.alpha = 0f; evento.animate().alpha(1f).setDuration(220).start() }
    }

    companion object {
        const val KEY = "player_island"
        /** De quanto em quanto a fila é relida com a ilha à vista: o mesmo ritmo do descanso ([SleepingHome.ILHA_MS]). */
        const val RELER_MS = br.paulo.tvlauncher.screensaver.SleepingHome.ILHA_MS

        /** Ligada de fábrica: só aparece junto com a barra que a pessoa chamou. */
        fun ligado(ctx: Context) = Extras.numero(ctx, KEY, 1) != 0
        fun alternar(ctx: Context) = Extras.definirNumero(ctx, KEY, if (ligado(ctx)) 0 else 1)

        /** A fila da casa sem o "tocando agora" (no player é o próprio vídeo). Pura (PlayerIslandTest). */
        fun filaDoPlayer(e: BarraIlha.Estado): List<BarraIlha.Evento> = BarraIlha.fila(e).filterNot { it.tipo == BarraIlha.Tipo.TOCANDO }
    }
}
