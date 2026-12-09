package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.AlarmClock
import android.text.SpannableStringBuilder
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import br.paulo.tvlauncher.alarm.AlarmScreenLogic
import br.paulo.tvlauncher.alarm.Datas
import br.paulo.tvlauncher.alarm.Despertador
import br.paulo.tvlauncher.home.CrossColumn
import br.paulo.tvlauncher.home.SonsCruz
import br.paulo.tvlauncher.home.TimeWheel
import br.paulo.tvlauncher.settings.Fontes
import java.util.Calendar

/**
 * A tela do despertador: abre com OK no relógio do topo. Também é o "app de despertador" do Android: atende
 * AlarmClock.ACTION_SET_ALARM (o que o Gemini/Assistente pode mandar ao ouvir "me acorda às 7") e ACTION_SHOW_ALARMS.
 *
 * Redesenho no jeito da cruz (18/11/2026; Paulo: "a tela de configuração de alarme tem que melhorar, UI e UX"):
 *  - LISTA: uma coluna sem caixas ([CrossColumn]); o alarme escolhido grande com o ponto laranja e, embaixo, os dias e
 *    quando toca; à direita, o próximo alarme em letra grande. OK edita; OK segurado liga/desliga sem abrir o editor.
 *  - EDITOR: a hora em dois roletes grandes ([TimeWheel]) à esquerda (▲▼ giram, setas laranja à vista); ◀▶ passam de
 *    hora para minuto e daí para as opções, uma coluna da cruz à direita. Cada opção mostra o valor no laranja; OK abre
 *    a lista de escolha ([Estilo.lista]) em vez de girar às cegas. No alto, a frase do resultado ("Toca amanhã às 07:30").
 *    VOLTAR salva (alarme novo só se a pessoa mexeu em algo): ninguém perde o que acabou de acertar.
 * As teclas são tratadas aqui ([dispatchKeyEvent]); as colunas não usam o foco do Android.
 */
class AlarmesActivity : Activity() {
    internal lateinit var conteudo: FrameLayout
    /** A prévia do som (editor). Para ao sair da tela, ao escolher outro e 4 s depois de começar. */
    internal var previa: android.media.MediaPlayer? = null
    internal val ui = android.os.Handler(android.os.Looper.getMainLooper())

    /**
     * Esconde [vistas] enquanto uma [Estilo.lista] está aberta: o véu da lista é translúcido e o que fica à direita da
     * tela (as opções do editor, o próximo alarme) aparecia por baixo das linhas, embaralhado (visto na Sala, 18/11/2026).
     * Devolve o "ao fechar". A contagem cobre a lista que reabre logo em seguida (dias avulsos): não pisca no meio.
     */
    private var listasAbertas = 0
    internal fun cobrir(vistas: List<View>): () -> Unit {
        listasAbertas++
        vistas.forEach { it.animate().alpha(0f).setDuration(Estilo.LISTA_FOCO_MS).start() }
        return {
            listasAbertas--
            ui.post { if (listasAbertas == 0) vistas.forEach { it.animate().alpha(1f).setDuration(Estilo.LISTA_FOCO_MS).start() } }
        }
    }
    internal val fimPrevia = Runnable { pararPrevia() }
    internal fun pararPrevia() { ui.removeCallbacks(fimPrevia); previa?.release(); previa = null }

    /** O que está na tela: a lista ou o editor (null = nenhum, ex.: só a confirmação de um pedido). */
    private var lista: AlarmesLista? = null
    private var editor: AlarmesEditor? = null

    /** OK segurado: hora em que desceu e se a ação de segurar já rodou (aí o soltar não faz o clique). */
    private var okDesceuEm = -1L
    private var okUsado = false

    override fun onStop() { super.onStop(); pararPrevia() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (VigiaAtualizacao.fechada(this)) return   // modo seguro: tela que derrubou esta versão (VigiaAtualizacao)
        conteudo = FrameLayout(this).apply {
            background = Estilo.fundoTela(context)   // o grafite da HOME
            // As colunas não usam o foco do Android; quem tem o foco é a tela, com o nome do que está escolhido (leitor de tela).
            isFocusable = true; isFocusableInTouchMode = true; defaultFocusHighlightEnabled = false
        }
        setContentView(conteudo)
        // Só trata o pedido na 1ª criação: recriada (ex.: girar/trocar config), a Activity recebe o MESMO intent e
        // criava o alarme de novo (achado 10 da revisão, 04/11/2026).
        val rascunho = savedInstanceState?.getBundle(SALVO_EDITOR)
        if (rascunho != null) voltarAoEditor(rascunho)
        else if (savedInstanceState != null || !tratarPedido(intent)) mostrarLista()
        // Recriada ou de volta do processo morto: o mesmo item da coluna e o mesmo atalho (TodaTelaEstadoTest, 09/12/2026).
        savedInstanceState?.let { s -> lista?.run {
            preencher(s.getInt(SALVO_ITEM, coluna.escolhido).coerceIn(0, iVolume))
            noAtalho = s.getInt(SALVO_ATALHO, -1).takeIf { it in atalhos.indices } ?: -1
            pintarAtalhos(); nomear()
        } }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        lista?.let { outState.putInt(SALVO_ITEM, it.coluna.escolhido); outState.putInt(SALVO_ATALHO, it.noAtalho) }
        // O editor aberto vira rascunho: a TV com pouca memória mata o processo enquanto a pessoa escolhe o som e,
        // sem isto, a volta caía na lista e a hora mexida se perdia (09/12/2026).
        editor?.let { ed -> outState.putBundle(SALVO_EDITOR, Bundle().apply {
            putInt("orig", ed.orig?.id ?: -1)
            putIntArray("v", valoresEmInts(ed.v)); putString("vNome", ed.v.nome); putString("vCena", ed.v.cena)
            putIntArray("ini", valoresEmInts(ed.inicio)); putString("iniNome", ed.inicio.nome); putString("iniCena", ed.inicio.cena)
            putInt("zona", ed.zona); putInt("item", ed.coluna.escolhido)
        }) }
    }

    private fun valoresEmInts(x: AlarmScreenLogic.Valores) =
        intArrayOf(x.hora, x.minuto, x.dias, if (x.ativo) 1 else 0, x.som, x.rampa, if (x.bomDia) 1 else 0)

    private fun valoresDe(i: IntArray?, nome: String?, cena: String?): AlarmScreenLogic.Valores? {
        if (i == null || i.size < 7) return null
        return AlarmScreenLogic.Valores(i[0].coerceIn(0, 23), i[1].coerceIn(0, 59), i[2], nome.orEmpty(), i[3] == 1, i[4], i[5], i[6] == 1, cena.orEmpty())
    }

    /** Reabre o editor com o rascunho salvo; o alarme que ele editava pode ter sido apagado nesse meio tempo (vira novo). */
    private fun voltarAoEditor(b: Bundle) {
        val id = b.getInt("orig", -1)
        val orig = if (id < 0) null else Despertador.listar(this).firstOrNull { it.id == id }
        val v = valoresDe(b.getIntArray("v"), b.getString("vNome"), b.getString("vCena"))
        if (v == null) { mostrarLista(); return }
        mostrarEditor(orig)
        editor?.restaurar(v, valoresDe(b.getIntArray("ini"), b.getString("iniNome"), b.getString("iniCena")),
            b.getInt("zona", 0), b.getInt("item", 0))
        nomear()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (!tratarPedido(intent)) mostrarLista()
    }

    /**
     * Pedido de outro app (Gemini): "criar alarme às H:M [nos dias X] [com nome Y]". Devolve true se fechou a tela
     * sozinho (quando o pedido diz para não mostrar a interface).
     */
    private fun tratarPedido(i: Intent?): Boolean {
        if (i?.action != AlarmClock.ACTION_SET_ALARM || !i.hasExtra(AlarmClock.EXTRA_HOUR)) return false
        // EXTRA_DAYS vem como Calendar.SUNDAY (1) .. Calendar.SATURDAY (7); no nosso formato, bit 0 = domingo.
        var dias = 0
        i.getIntegerArrayListExtra(AlarmClock.EXTRA_DAYS)?.forEach { d -> if (d in 1..7) dias = dias or (1 shl (d - 1)) }
        val novo = Despertador.Alarme(
            0, i.getIntExtra(AlarmClock.EXTRA_HOUR, 7).coerceIn(0, 23), i.getIntExtra(AlarmClock.EXTRA_MINUTES, 0).coerceIn(0, 59),
            dias, i.getStringExtra(AlarmClock.EXTRA_MESSAGE).orEmpty(), true)

        // Quem pediu? (achado 20 da revisão, 04/11/2026) A tela atende SET_ALARM de qualquer app, e com EXTRA_SKIP_UI
        // um app qualquer criava alarmes em silêncio. Agora só o Assistente e o sistema criam direto; qualquer outro
        // app passa por uma confirmação na tela. getLaunchedFromPackage (Android 14) vem do sistema — o app que chama
        // não consegue falsificar (ao contrário do "referrer").
        val quem = if (android.os.Build.VERSION.SDK_INT >= 34) launchedFromPackage else null
        android.util.Log.i("TvLauncher.Alarme", "SET_ALARM de $quem: ${Despertador.horaTexto(novo)}")
        if (quem == null || quem !in CONFIAVEIS) {
            confirmarPedido(novo, quem)
            return true
        }
        val a = Despertador.salvar(this, novo)
        Toast.makeText(this, getString(R.string.al_criado, Despertador.horaTexto(a)), Toast.LENGTH_LONG).show()
        if (i.getBooleanExtra(AlarmClock.EXTRA_SKIP_UI, false)) { finish(); return true }
        mostrarLista(focarId = a.id)
        return true
    }

    /** Pedido de app desconhecido: só cria se a pessoa apertar OK em "Criar". Voltar/Cancelar = não cria nada. */
    private fun confirmarPedido(novo: Despertador.Alarme, quem: String?) {
        val nomeApp = quem?.let { p -> try { packageManager.getApplicationLabel(packageManager.getApplicationInfo(p, 0)).toString() } catch (e: Exception) { p } }
            ?: getString(R.string.al_um_app)
        CaixaTv(this)
            .setTitle(getString(R.string.al_criar_q, Despertador.horaTexto(novo)))
            .setMessage(getString(R.string.al_pedido, nomeApp))
            .setPositiveButton(getString(R.string.al_criar)) { _, _ ->
                val a = Despertador.salvar(this, novo)
                Toast.makeText(this, getString(R.string.al_criado, Despertador.horaTexto(a)), Toast.LENGTH_LONG).show()
                mostrarLista(focarId = a.id)
            }
            .setNegativeButton(getString(R.string.comum_cancelar)) { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .show()
    }

    companion object {
        private const val SALVO_ITEM = "alarmes_item"
        private const val SALVO_ATALHO = "alarmes_atalho"
        private const val SALVO_EDITOR = "alarmes_editor"
        /** Quem cria alarme direto, sem confirmação: o Assistente da TV ("Ok Google, me acorda às 7") e o sistema. */
        /** Quem cria direto, sem confirmação (Assistente, sistema e o menu de apps do Google TV, onde quem toca é a própria pessoa). Também vale para o TimerActivity. */
        val CONFIAVEIS = setOf("com.google.android.katniss", "com.google.android.googlequicksearchbox", "android", "com.google.android.apps.tv.launcherx")
        /** OK segurado por este tempo = a ação de segurar (o mesmo da cruz). */
        private const val SEGURAR_MS = 500L
        /** A prévia do som toca este tanto. */
        internal const val PREVIA_MS = 4000L
        internal const val ATALHO_ACORDAR = 7
        internal const val ATALHO_DORMIR = 23
    }

    // ---------------------------------------------------------------- teclas

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val k = e.keyCode
        if (lista == null && editor == null) return super.dispatchKeyEvent(e)
        if (k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER || k == KeyEvent.KEYCODE_NUMPAD_ENTER) {
            when (e.action) {
                KeyEvent.ACTION_DOWN -> if (e.repeatCount == 0) { okDesceuEm = e.eventTime; okUsado = false }
                    else if (okDesceuEm >= 0 && !okUsado && e.eventTime - okDesceuEm >= SEGURAR_MS) { okUsado = true; segurarOk() }
                KeyEvent.ACTION_UP -> { if (okDesceuEm >= 0 && !okUsado) apertarOk(); okDesceuEm = -1 }
            }
            return true
        }
        val seta = k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN || k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT
        if (!seta) return super.dispatchKeyEvent(e)
        if (e.action == KeyEvent.ACTION_DOWN) {
            // Segurando a tecla, o controle repete ~20 vezes por segundo: o rolete girava rápido demais para parar na
            // hora certa (Paulo, 18/11/2026). Repetições só passam no ritmo de AlarmScreenLogic.RITMO_SEGURANDO_MS.
            if (!AlarmScreenLogic.passaRepeticao(e.repeatCount, ultimaSetaEm, e.eventTime)) return true
            ultimaSetaEm = e.eventTime
            lista?.seta(k)
            editor?.seta(k, e.repeatCount > 0)
            nomear()
        }
        return true
    }

    private var ultimaSetaEm = 0L

    // Um só dono por vez: o OK da lista abre o editor, e o mesmo OK não pode chegar ao editor recém-aberto.
    private fun apertarOk() { val l = lista; if (l != null) l.ok() else editor?.ok(); nomear() }
    private fun segurarOk() { lista?.segurar(); nomear() }

    /** O nome da tela para o leitor de tela = o que está escolhido agora (e a tela fica com o foco). */
    private fun nomear() {
        conteudo.contentDescription = lista?.descricaoAtual() ?: editor?.descricao()
        if (!conteudo.hasFocus()) conteudo.requestFocus()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        val ed = editor
        if (ed != null) { ed.voltar(); return }
        @Suppress("DEPRECATION") super.onBackPressed()
    }

    internal fun som(s: SonsCruz.Som) = SonsCruz.tocar(this, s)

    // ---------------------------------------------------------------- peças comuns

    internal fun texto(sp: Float, cor: Int, peso: Int) = TextView(this).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp); setTextColor(cor); typeface = Fontes.nunito(peso); includeFontPadding = false
    }

    /**
     * Título da tela no padrão de todas as outras (branco, caixa normal, tamanho de título). Antes era "DESPERTADOR 1 de 2"
     * em laranja, no mesmo estilo do rótulo "PRÓXIMO ALARME": dois rótulos e nenhum título (crítica de design 19/11/2026).
     */
    @Suppress("UNUSED_PARAMETER")
    internal fun cabecalho(nome: String, pos: Int, total: Int): CharSequence = nome

    internal fun novoCabecalho() = texto(Estilo.Papel.TITULO.sp, Estilo.TEXTO, 700)

    /** "Repetir   Seg a sex": o nome da opção em branco e o valor no laranja (o acento = "o que está escolhido"). */
    internal fun opcao(nome: String, valor: String): CharSequence {
        val sb = SpannableStringBuilder(nome)
        if (valor.isEmpty()) return sb
        sb.append("   ")
        val ini = sb.length
        sb.append(valor)
        // Valor em creme: o laranja fica só para marca, foco e progresso (crítica de design 19/11/2026).
        sb.setSpan(ForegroundColorSpan(Estilo.TEXTO_2), ini, sb.length, 0)
        return sb
    }

    /** "hoje às 07:00", "amanhã às 07:00" ou "seg., 3 às 07:00". */
    internal fun quando(ms: Long): String {
        val c = Calendar.getInstance().apply { timeInMillis = ms }
        // Conta DATAS (Datas.diasAte), não milissegundos: a conta antiga esquecia os segundos de agora e "amanhã" saía "hoje".
        val dia = when (Datas.diasAte(ms, System.currentTimeMillis())) {
            0L -> getString(R.string.al_hoje)
            1L -> getString(R.string.al_amanha)
            else -> java.text.SimpleDateFormat("EEE, d", java.util.Locale.getDefault()).format(c.time)
        }
        return getString(R.string.al_dia_as, dia, TimeText.hourMinute(c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE)))
    }

    internal fun dp(v: Int) = (v * resources.displayMetrics.density + 0.5f).toInt()

    internal fun lp(larg: Int, alt: Int, x: Int, y: Int) = FrameLayout.LayoutParams(larg, alt, Gravity.TOP or Gravity.START).apply {
        marginStart = dp(x); topMargin = dp(y)
    }

    // ---------------------------------------------------------------- lista

    internal fun mostrarLista(focarId: Int? = null) {
        pararPrevia()
        editor = null
        conteudo.removeAllViews()
        lista = AlarmesLista(this, focarId)
        nomear()
    }

    // A lista (alarmes, novo, volume e atalhos): AlarmesLista.kt (Refatoração G, fase 5).

    // ---------------------------------------------------------------- editor

    internal fun mostrarEditor(a: Despertador.Alarme?, previa: Pair<Int, Int>? = null) {
        pararPrevia()
        lista = null
        conteudo.removeAllViews()
        editor = AlarmesEditor(this, a, previa)
        nomear()
    }
}
