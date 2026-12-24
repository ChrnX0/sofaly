package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.panel.DestinoPainel
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import br.paulo.tvlauncher.family.PinTv
import br.paulo.tvlauncher.observer.SentryTv
import br.paulo.tvlauncher.observer.SofyCommunityTv
import br.paulo.tvlauncher.observer.SofyConsent
import br.paulo.tvlauncher.observer.SofyDrawable
import br.paulo.tvlauncher.observer.SofyMotion
import br.paulo.tvlauncher.observer.SofyPolicy
import br.paulo.tvlauncher.observer.SofyFleetTv
import br.paulo.tvlauncher.panel.PainelArmazem

/**
 * "Ajudar outras casas" (rede de Sofys, passo 3; Paulo 27/11/2026: opt-in, nunca ligado de fábrica, com o sofáTV).
 *
 * Por quê: a TV só manda o pacote do dia ([SofyFleetTv]) com o consentimento de quem mora aqui, e consentimento só vale
 * se a pessoa entendeu o que vai e o que não vai. Para quê: uma pergunta curta em letra grande ("Vamos ajudar outras
 * casas?") e, para quem quer saber, "Como funciona?" com as duas listas: o que vai e o que nunca sai. Proposta C do
 * estudo (artefato "Ajudar outras casas"), referências do Mobbin: Alan (pergunta curta), Outlook (lista do que não vai),
 * Skype e Duolingo ABC (o mascote falando).
 *
 * Regras de consentimento: "Sim" e "Agora não" do mesmo tamanho, o foco começa em "Agora não" (ninguém aceita sem
 * querer) e o mesmo lugar desliga ([MODE_SETTINGS], em "O que a Sofy sabe").
 *
 * O sofáTV é a Sofy ([SofyDrawable], 27/11/2026): ao abrir, um pulinho atento; no "Sim", alegria; no "Agora não", um
 * tchauzinho simpático (nunca triste nem cobrando, para não pesar na escolha). Cada gesto toca uma vez (até 1,5 s) e a tela
 * fecha no fim dele. Referências do Mobbin: Duolingo (mascote calmo ao lado do pedido de contatos), Tolan (o "oi" com a
 * mão); o contrário do Fetch (mãozinha apontando para "Permitir"). Animações desligadas, alto contraste ou movimento
 * PARADO: ela fica na pose final e a tela fecha na hora.
 */
class HelpOtherHomesActivity : Activity() {
    companion object {
        /** Vindo das Configurações: mostra o estado (ligado/desligado) e as ações em vez da pergunta. */
        const val EXTRA_MODE = "mode"
        const val MODE_SETTINGS = "settings"
        /** A pergunta de novo, porque o que vai mudou desde o "Sim" ([SofyCommunityTv.needsReask]). */
        const val EXTRA_REASK = "reask"
        private const val KEY_ASKED = "help_homes_asked"
        private const val KEY_REASKED = "help_homes_reasked"

        /** Na configuração inicial: pergunta uma vez só (quem já respondeu ou já ligou não vê de novo). */
        fun askOnce(ctx: Context) {
            val p = ctx.getSharedPreferences(Prefs.LAUNCHER, Context.MODE_PRIVATE)
            if (p.getBoolean(KEY_ASKED, false) || SofyCommunityTv.sharing(ctx)) return
            p.edit().putBoolean(KEY_ASKED, true).apply()
            ctx.startActivity(Intent(ctx, HelpOtherHomesActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }

        /**
         * #541 (28/11/2026): quem disse "Sim" a um texto mais velho para de mandar na hora ([SofyConsent]) e, na volta à
         * HOME, vê a pergunta de novo, uma vez por versão do texto, com "O que vai mudou". Sem resposta, segue desligado.
         */
        fun reaskIfChanged(ctx: Context) {
            if (!SofyCommunityTv.needsReask(ctx)) return
            val p = ctx.getSharedPreferences(Prefs.LAUNCHER, Context.MODE_PRIVATE)
            val v = "${SofyConsent.SHARE_VERSION}.${SofyConsent.FLEET_VERSION}"
            if (p.getString(KEY_REASKED, "") == v) return
            p.edit().putString(KEY_REASKED, v).putBoolean(KEY_ASKED, true).apply()
            ctx.startActivity(Intent(ctx, HelpOtherHomesActivity::class.java).putExtra(EXTRA_REASK, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    private enum class View0 { ASK, HOW, SETTINGS, TODAY }
    private var tela = View0.ASK
    private var antesDoDetalhe = View0.ASK
    private fun abrirDetalhe() { antesDoDetalhe = tela; tela = View0.HOW; montar() }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (VigiaAtualizacao.fechada(this)) return
        tela = if (intent.getStringExtra(EXTRA_MODE) == MODE_SETTINGS) View0.SETTINGS else View0.ASK
        montar(pular = true)
    }

    @Deprecated("Activity simples, sem AndroidX")
    override fun onBackPressed() {
        // Voltar no detalhe volta para de onde ele foi aberto (a pergunta ou as Configurações); na pergunta, BACK = "Agora não" (ninguém fica preso aqui).
        when (tela) {
            View0.HOW -> { tela = antesDoDetalhe; montar() }
            View0.TODAY -> { tela = View0.SETTINGS; montar() }
            else -> @Suppress("DEPRECATION") super.onBackPressed()
        }
    }

    private fun montar(pular: Boolean = false) = when (tela) {
        View0.ASK -> ask(pular)
        View0.HOW -> how()
        View0.SETTINGS -> settings()
        View0.TODAY -> today()
    }

    private fun raiz(central: Boolean) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = Estilo.fundoTela(context)
        gravity = if (central) Gravity.CENTER else Gravity.TOP
        clipChildren = false; clipToPadding = false
        setPaddingRelative(dp(Estilo.MARGEM_LATERAL), dp(Estilo.MARGEM_VERTICAL + 9), dp(Estilo.MARGEM_LATERAL), dp(Estilo.MARGEM_VERTICAL))
    }

    /** A Sofy da pergunta: guardada para reagir ao "Sim" e ao "Agora não". */
    private var sofy: SofyDrawable? = null
    private var saindo = false

    /** O sofáTV com rosto (a Sofy). [pular]: o pulinho atento ao abrir; sem ele, já na pose parada. */
    private fun mascote(larguraDp: Int, pular: Boolean) = ImageView(this).apply {
        val d = SofyDrawable(this@HelpOtherHomesActivity, SofyPolicy.Expression.ATTENTIVE)
        sofy = d
        setImageDrawable(d)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        layoutParams = LinearLayout.LayoutParams(dp(larguraDp), dp(larguraDp * 132 / 164)).apply { gravity = Gravity.CENTER_HORIZONTAL }
        if (pular) postDelayed({ d.start() }, 400)
    }

    private fun titulo(t: String) = Estilo.texto(this, Estilo.Papel.TITULO, t).apply { gravity = Gravity.CENTER }

    private fun frase(t: CharSequence) = Estilo.texto(this, Estilo.Papel.LEGENDA, t).apply {
        textSize = Estilo.Papel.CORPO.sp; gravity = Gravity.CENTER; maxWidth = dp(620); setLineSpacing(0f, 1.25f)
    }

    private fun botoes(vararg bs: TextView) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; clipChildren = false; clipToPadding = false
        bs.forEachIndexed { i, b -> addView(b, LinearLayout.LayoutParams(dp(220), -2).apply { if (i > 0) marginStart = dp(Estilo.E2) }) }
    }

    private fun botao(rotulo: Int, aoClicar: () -> Unit) = Estilo.botao(this, getString(rotulo), primario = false).apply { setOnClickListener { aoClicar() } }

    private fun sim() = botao(R.string.hoh_yes) { escolher(true) }
    private fun agoraNao() = botao(R.string.hoh_not_now) { escolher(false) }

    private fun escolher(on: Boolean) {
        if (saindo) return
        saindo = true
        SofyCommunityTv.setSharing(this, on, fleet = on)   // #541: só esta tela, com a lista do que vai, dá o consentimento da frota
        PainelArmazem.registrar(this, "tv", getString(R.string.hoh_title_short), if (on) "ligado" else "desligado")
        val fim = {
            if (on) AvisoTv.rapido(applicationContext, getString(R.string.hoh_title_short), getString(R.string.hoh_thanks))
            finish()
        }
        // A Sofy reage e a tela fecha no fim do gesto; sem movimento (ou fora da pergunta), fecha na hora.
        val d = sofy?.takeIf { tela == View0.ASK } ?: return fim()
        d.expression = if (on) SofyPolicy.Expression.HAPPY else SofyPolicy.Expression.WAVE
        d.start()
        if (!d.isRunning) return fim()
        window.decorView.postDelayed({ if (!isFinishing) fim() }, SofyMotion.clip(d.expression).lengthMs + 150)
    }

    // ------------------------------------------------------------------ tela 1: a pergunta

    private fun ask(pular: Boolean) {
        val r = raiz(central = true)
        r.addView(mascote(150, pular))
        r.addView(titulo(getString(R.string.hoh_question)), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(Estilo.E3) })
        val linha = if (intent.getBooleanExtra(EXTRA_REASK, false)) R.string.hoh_line_changed else R.string.hoh_line
        r.addView(frase(getString(linha)), LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(Estilo.E1); gravity = Gravity.CENTER_HORIZONTAL })
        val nao = agoraNao()
        r.addView(botoes(sim(), nao, botao(R.string.hoh_how) { abrirDetalhe() }),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(Estilo.E3 + 8) })
        setContentView(r)
        nao.requestFocus()
    }

    // ------------------------------------------------------------------ tela 2: como funciona

    private fun coluna(cab: Int, corCab: Int, itens: Int) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = Estilo.fundo(context, Estilo.SUPERFICIE, Estilo.RAIO, Estilo.BORDA)
        setPaddingRelative(dp(Estilo.E3), dp(Estilo.E2), dp(Estilo.E3), dp(Estilo.E2))
        addView(Estilo.texto(context, Estilo.Papel.CORPO, getString(cab)).apply { setTextColor(corCab); typeface = Typeface.DEFAULT_BOLD })
        resources.getStringArray(itens).forEach { item ->
            addView(Estilo.texto(context, Estilo.Papel.LEGENDA, "•  $item"), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        }
    }

    private fun how() {
        val r = raiz(central = false)
        r.addView(Estilo.tituloTela(this, getString(R.string.hoh_how_title)))
        r.addView(Estilo.texto(this, Estilo.Papel.LEGENDA, getString(R.string.hoh_how_line)), LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(4) })
        r.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(coluna(R.string.hoh_goes, DesignTokens.OK, R.array.hoh_goes_list), LinearLayout.LayoutParams(0, -2, 1f))
            addView(coluna(R.string.hoh_never, Estilo.ERRO, R.array.hoh_never_list), LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(Estilo.E2) })
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(Estilo.E3) })
        r.addView(Estilo.texto(this, Estilo.Papel.LEGENDA, getString(R.string.hoh_back_here)), LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(Estilo.E2) })
        val nao = agoraNao()
        r.addView(botoes(sim(), nao).apply { gravity = Gravity.START }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(Estilo.E3) })
        setContentView(r)
        nao.requestFocus()
    }

    // ------------------------------------------------------------------ nas Configurações: estado e ações

    private fun settings() {
        val on = SofyCommunityTv.sharing(this)
        val fleet = SofyCommunityTv.fleetConsent(this)
        // Molde das telas de ajuste (ColumnsScreen; passada da Sala 27/11/2026: esta ainda era a coluna única esticada).
        // O estado fica no subtítulo, à vista; o que cada ação faz vai para a coluna da direita. Três estados (#541):
        // tudo (o "Sim" daqui), só as fichas (ligado pelo painel, que promete menos) ou nada.
        val estado = when { fleet -> R.string.hoh_state_on; on -> R.string.hoh_state_lessons; else -> R.string.hoh_state_off }
        val t = ColumnsScreen(this, getString(R.string.hoh_title_short), getString(estado))
        val lista = t.section(getString(R.string.hoh_title_short))
        var primeira: View? = null
        fun linha(tit: Int, d: Int, aoClicar: () -> Unit) {
            val l = Estilo.linhaOpcao(this, getString(tit)).apply { setOnClickListener { aoClicar() } }
            t.describe(l) { ColumnsScreen.Info(null, getString(tit), getString(d)) }
            lista.addView(l, t.lpRow())
            if (primeira == null) primeira = l
        }
        if (!fleet) linha(R.string.hoh_start, R.string.hoh_start_det) { abrirDetalhe() }
        if (on) linha(R.string.hoh_stop, R.string.hoh_stop_det) { comPin { SofyCommunityTv.setSharing(this, false); montar() } }
        // Defeitos ao Sentry (opt-in à parte, desligado de fábrica; sem DSN no build a linha nem aparece).
        if (SentryTv.available()) {
            if (SentryTv.on(this)) linha(R.string.hoh_sentry_stop, R.string.hoh_sentry_stop_det) { SentryTv.set(this, false); montar() }
            else linha(R.string.hoh_sentry_start, R.string.hoh_sentry_start_det) {
                SentryTv.set(this, true)
                AvisoTv.rapido(applicationContext, getString(R.string.hoh_title_short), getString(R.string.hoh_sentry_thanks))
                montar()
            }
        }
        linha(R.string.hoh_today, R.string.hoh_today_det) { tela = View0.TODAY; montar() }
        linha(R.string.hoh_forget, R.string.hoh_forget_det) {
            comPin {
                SofyFleetTv.forget(this)
                AvisoTv.rapido(applicationContext, getString(R.string.hoh_title_short), getString(R.string.hoh_forgot))
            }
        }
        AjustarNoCelular.naColuna(this, t, lista, DestinoPainel.AJUDAR_CASAS, getString(R.string.hoh_title_short))
        setContentView(t.root)
        t.start(primeira)
    }

    /** Desligar e esquecer pedem o PIN quando a casa tem PIN (como "O que a Sofy sabe"). Ligar não: é só um pedido. */
    private fun comPin(feito: () -> Unit) {
        if (PainelArmazem.temPin(this)) PinTv.pedir(this, getString(R.string.hoh_title_short)) { certo -> if (certo) feito() } else feito()
    }

    // ------------------------------------------------------------------ o que vai hoje, campo por campo

    private fun today() {
        val (raiz, lista) = Estilo.telaLista(this, getString(R.string.hoh_today), getString(R.string.hoh_today_sub))
        // As duas coisas que o switch manda, cada uma com o endereço para onde vai (a tela promete "exatamente o que vai").
        // #541: só o que vai DE FATO; a metade sem consentimento aparece como "não vai", nunca como se fosse.
        val naoVai = getString(R.string.hoh_today_off)
        val texto = runCatching {
            org.json.JSONObject()
                .put(SofyFleetTv.URL_CASES, if (SofyCommunityTv.fleetConsent(this)) SofyFleetTv.today(this) else naoVai)
                .put(SofyCommunityTv.URL_LESSONS, if (SofyCommunityTv.sharing(this)) SofyCommunityTv.todayBody(this) ?: org.json.JSONObject() else naoVai)
                .apply {
                    SentryTv.url()?.let { u ->
                        put(u, if (SentryTv.on(this@HelpOtherHomesActivity)) SentryTv.todayBody(this@HelpOtherHomesActivity, br.paulo.tvlauncher.observer.DesempenhoTv.lentoParaSentry(this@HelpOtherHomesActivity)) else naoVai)
                    }
                }
                .apply { if (SentryTv.available() && SentryTv.on(this@HelpOtherHomesActivity)) put("sentry_state (not sent)", SentryTv.state(this@HelpOtherHomesActivity, System.currentTimeMillis())) }
                .toString(2)
                .replace("\\/", "/")   // o JSONObject do Android escreve "https:\/\/api..."; na tela fica o endereço como se lê
        }.getOrDefault("{}")
        val t = Estilo.texto(this, Estilo.Papel.LEGENDA, texto).apply {
            typeface = Typeface.MONOSPACE; isFocusable = true; setTextIsSelectable(false)
            background = Estilo.fundo(context, Estilo.SUPERFICIE, Estilo.RAIO, Estilo.BORDA)
            setPaddingRelative(dp(Estilo.E3), dp(Estilo.E2), dp(Estilo.E3), dp(Estilo.E2))
        }
        // O pacote pode ser maior que a tela: a coluna já rola; o texto ganha foco para o controle descer com ele.
        lista.addView(t, LinearLayout.LayoutParams(-1, -2))
        setContentView(raiz)
        t.requestFocus()
    }

}
