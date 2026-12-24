package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import br.paulo.tvlauncher.alarm.NaoPerturbe
import br.paulo.tvlauncher.alarm.NaoPerturbeTv
import br.paulo.tvlauncher.games.JogosTv
import br.paulo.tvlauncher.observer.SofyDrawable

/**
 * Aviso por cima de QUALQUER tela (Netflix, YouTube, a HOME…): o recado mandado pelo painel e o aviso de chuva
 * (05/11/2026). Uma pílula de vidro no canto de cima à direita que some sozinha depois de alguns segundos.
 *
 * Por que a janela é do serviço de acessibilidade (TYPE_ACCESSIBILITY_OVERLAY) e não uma janela flutuante comum: é a
 * mesma escolha do PareamentoNaTv — medido em 04/11/2026, há telas do sistema que escondem as janelas flutuantes de
 * apps, e a de acessibilidade não entra nesse bloqueio. Sem o serviço ligado não dá para mostrar ([mostrar] = false).
 *
 * A janela NÃO pega o foco (FLAG_NOT_FOCUSABLE): quem está vendo um filme continua com o controle no filme. Para
 * fechar antes da hora, o VOLTAR do controle fecha o aviso (o serviço de teclas pergunta a [teclaVoltar] primeiro);
 * esse VOLTAR não chega ao app da frente, para não sair do filme sem querer.
 *
 * TV com a tela apagada: o recado fica GUARDADO ([KeptNotices]) e aparece quando a tela acender (até [VALIDADE_PENDENTE_MS]),
 * um por vez, na ordem em que chegaram;
 * o aviso de chuva não espera ([mostrar] com guardarSeApagada = false), porque passaria da hora.
 */
object AvisoTv {
    private const val TAG = "TvLauncher.Aviso"
    private const val PREFS = "aviso_tv"
    private const val SOFY_DP = 60   // a Sofy inteira na pílula; 44 dp ficou pequeno a 3 m (Sala, 20/11/2026): agora ~50% maior
    private const val FOTO_MIN_DP = 96   // a foto do recado encolhe até aqui para o texto caber inteiro
    private const val VALIDADE_PENDENTE_MS = 12 * 60 * 60_000L   // recado de mais de 12 h atrás já não serve

    private val principal = Handler(Looper.getMainLooper())
    private var janela: View? = null
    private var fecharDepois: Runnable? = null
    @Volatile private var vistoAtual: String? = null   // id do recado da família na tela (OK = "❤ Vi")
    private var ouvindoTela = false

    enum class Resultado { MOSTRADO, GUARDADO, DESCARTADO, SEM_ACESSIBILIDADE, SEGURADO }

    /**
     * Mostra o aviso agora (ou guarda até a tela acender). Pode chamar de qualquer thread.
     * [segundos] = quanto tempo fica na tela, no mínimo o de ler o texto ([NoticeTime]); [som] = dois bipes curtos para chamar a atenção.
     */
    fun mostrar(
        ctx: Context, titulo: String, texto: String, segundos: Int, som: Boolean, guardarSeApagada: Boolean,
        imagem: android.graphics.Bitmap? = null,   // recado com foto (10/11/2026, RecadoImagem.kt); não é guardado com a tela apagada
        icone: android.graphics.drawable.Drawable? = null,   // ícone de linha à esquerda (sistema de design); null = ponto de luz
        historico: Boolean = true,   // false = confirmação curta, fora da central de avisos do painel rápido (ideia 35)
        prioridade: NaoPerturbe.Tipo = NaoPerturbe.Tipo.COMUM,   // elevação 11.4: alarme, campainha, alerta oficial e regra passam
        vistoId: String? = null,   // recado da família conectada (17/11/2026, "❤ Vi"): OK no aviso marca como visto (FamiliaVistos)
    ): Resultado {
        val app = ctx.applicationContext
        if (historico) guardarNoHistorico(app, titulo, texto)
        // Elevação 11.4: não perturbe (filme, madrugada, visita). Confirmação curta (sem histórico) passa: a pessoa pediu.
        if (historico && runCatching { NaoPerturbeTv.segurar(app, titulo, texto, prioridade, guardarSeApagada) }.getOrDefault(false)) {
            NotificacoesTv.avisarMudanca()
            // SEGURADO, não GUARDADO: GUARDADO quer dizer "tela apagada", e o MCP respondia "a TV está dormindo" com a
            // TV acesa no meio do filme (Revisão, checklist 261, 04/12/2026).
            return if (guardarSeApagada) Resultado.SEGURADO else Resultado.DESCARTADO
        }
        NotificacoesTv.avisarMudanca()
        // Modo jogo (card Jogos, 14/11/2026): o aviso fica só na central de avisos (painel rápido), sem cartão por cima do jogo.
        if (JogosTv.modoJogoAgora(app)) return Resultado.DESCARTADO.also { Log.i(TAG, "modo jogo: aviso só na central ($titulo)") }
        if (TvAccessibility.service == null) return Resultado.SEM_ACESSIBILIDADE
        if (!telaAcesa(app)) {
            if (!guardarSeApagada) return Resultado.DESCARTADO.also { Log.i(TAG, "tela apagada: aviso descartado ($titulo)") }
            mudarGuardados(app) { KeptNotices.add(it, KeptNotices.Item(titulo, texto, segundos, som, System.currentTimeMillis(), vistoId)) }
            principal.post { esperarTelaAcender(app) }
            return Resultado.GUARDADO
        }
        principal.post { abrirJanela(titulo, texto, segundos, som, imagem, icone, vistoId) }
        return Resultado.MOSTRADO
    }

    /**
     * Aviso curto de confirmação ("Claude abriu a Previsão", "Despertador salvo"): substitui os Toasts do Android, que
     * eram outro formato e outro lugar da tela. Sem o serviço de acessibilidade, cai no Toast (melhor que nada).
     */
    /** O AvisoTv como [TvNotice.Display]: os módulos de área (que não enxergam o app) mostram avisos por ele. */
    val comoTvNotice = object : TvNotice.Display {
        override fun show(
            ctx: Context, title: String, text: String, seconds: Int, sound: Boolean, keepIfScreenOff: Boolean,
            image: android.graphics.Bitmap?, icon: android.graphics.drawable.Drawable?,
            history: Boolean, priority: NaoPerturbe.Tipo, seenId: String?,
        ): TvNotice.Result = when (mostrar(ctx, title, text, seconds, sound, keepIfScreenOff, image, icon, history, priority, seenId)) {
            Resultado.MOSTRADO -> TvNotice.Result.SHOWN
            Resultado.GUARDADO -> TvNotice.Result.KEPT
            Resultado.DESCARTADO -> TvNotice.Result.DROPPED
            Resultado.SEM_ACESSIBILIDADE -> TvNotice.Result.NO_ACCESSIBILITY
            Resultado.SEGURADO -> TvNotice.Result.HELD
        }

        override fun quick(ctx: Context, title: String, text: String, seconds: Int) = rapido(ctx, title, text, seconds)
    }

    /** Distância do aviso ao pé da tela: acima dos cards da fileira de baixo (que vão até ~155 dp do pé). */
    const val AVISO_Y_DP = 164

    fun rapido(ctx: Context, titulo: String, texto: String, segundos: Int = 5) {
        val r = mostrar(ctx, titulo, texto, segundos, som = false, guardarSeApagada = false, historico = false)
        if (r == Resultado.SEM_ACESSIBILIDADE) principal.post {
            try { android.widget.Toast.makeText(ctx.applicationContext, "$titulo: $texto", android.widget.Toast.LENGTH_LONG).show() } catch (_: Exception) {} // o toast é um reforço do aviso; a notificação principal já foi mostrada
        }
    }

    /** O serviço de teclas chama isto antes de tudo: VOLTAR com um aviso na tela fecha o aviso (true = tecla usada). */
    // ---------------------------------------------------------------- central de avisos (ideia 35)

    private const val PREFS_HISTORICO = "aviso_tv_historico"

    /** Os avisos do launcher dos últimos dias, do mais novo para o mais velho (painel rápido). */
    fun historico(ctx: Context): List<HistoricoAvisos.Item> = HistoricoAvisos.validos(
        HistoricoAvisos.deJson(ctx.getSharedPreferences(PREFS_HISTORICO, Context.MODE_PRIVATE).getString("lista", null)),
        System.currentTimeMillis())

    @Synchronized private fun mudarHistorico(ctx: Context, f: (List<HistoricoAvisos.Item>) -> List<HistoricoAvisos.Item>) {
        val p = ctx.applicationContext.getSharedPreferences(PREFS_HISTORICO, Context.MODE_PRIVATE)
        p.edit().putString("lista", HistoricoAvisos.paraJson(f(HistoricoAvisos.deJson(p.getString("lista", null))))).apply()
    }

    private fun guardarNoHistorico(app: Context, titulo: String, texto: String) =
        mudarHistorico(app) { HistoricoAvisos.acrescentar(it, HistoricoAvisos.Item(titulo, texto, System.currentTimeMillis())) }

    fun dispensarDoHistorico(ctx: Context, quando: Long) { mudarHistorico(ctx) { HistoricoAvisos.remover(it, quando) }; NotificacoesTv.avisarMudanca() }
    fun limparHistorico(ctx: Context) { mudarHistorico(ctx) { emptyList() }; NotificacoesTv.avisarMudanca() }

    /**
     * OK com um recado da família na tela (17/11/2026, "❤ Vi"): marca o recado como visto, fecha o aviso e confirma.
     * Só vale enquanto o aviso de um recado com remetente está aberto (no máximo os segundos dele); fora disso o OK
     * segue para o app da frente, como sempre.
     */
    fun teclaOk(e: KeyEvent): Boolean {
        val id = vistoAtual ?: return false
        if (janela == null || e.keyCode !in setOf(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER)) return false
        if (e.action == KeyEvent.ACTION_UP) principal.post {
            val svc = TvAccessibility.service ?: return@post
            fechar()
            val quem = FamiliaVistos.marcar(svc, id)
            rapido(svc, "❤", svc.getString(R.string.famc_vi_ok, quem ?: svc.getString(R.string.famc_alguem)), 4)
        }
        return true
    }

    fun teclaVoltar(e: KeyEvent): Boolean {
        if (janela == null || e.keyCode != KeyEvent.KEYCODE_BACK) return false
        // Fecha no "sobe" da tecla; o "desce" também é engolido, senão o app da frente veria só metade da tecla.
        if (e.action == KeyEvent.ACTION_UP) principal.post { fechar() }
        return true
    }

    private fun telaAcesa(app: Context) = app.getSystemService(PowerManager::class.java)?.isInteractive != false

    // ---------------------------------------------------------------- recado guardado (tela apagada)

    /**
     * O processo voltou (serviço de acessibilidade ligado de novo): um recado guardado com a tela apagada continua no disco,
     * mas quem esperava a tela acender morreu com o processo. Sem isto ele nunca aparecia (24/12/2026).
     */
    fun retomar(ctx: Context) {
        val app = ctx.applicationContext
        Fundo.rodar("aviso-guardado") {
            if (mudarGuardados(app) { it }.isEmpty()) return@rodar
            principal.post { if (telaAcesa(app)) entregarGuardado(app) else esperarTelaAcender(app) }
        }
    }

    private fun esperarTelaAcender(app: Context) {
        if (ouvindoTela) return
        ouvindoTela = true
        // Receiver registrado em código (SCREEN_ON não chega a receiver do manifest). Vive enquanto o processo vive;
        // como o serviço de acessibilidade segura o processo, é suficiente. Sai assim que entrega o recado.
        app.registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                try { app.unregisterReceiver(this) } catch (_: Exception) {}   // limpeza: se já estava fechado/solto, não muda nada
                ouvindoTela = false
                // 3 s: dá tempo da imagem voltar na TV antes do cartão aparecer.
                principal.postDelayed({ entregarGuardado(app) }, 3000)
            }
        }, IntentFilter(Intent.ACTION_SCREEN_ON))
    }

    /**
     * Lê e muda a fila guardada, já sem os vencidos; devolve como ficou. Com trava: um recado pode chegar pelo painel no
     * meio da entrega, e sumiria. Quem atualizou com um aviso no formato antigo (um só, campos soltos) não o perde.
     */
    @Synchronized private fun mudarGuardados(app: Context, f: (List<KeptNotices.Item>) -> List<KeptNotices.Item>): List<KeptNotices.Item> {
        val p = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val antigo = p.getString("titulo", null)?.let {
            KeptNotices.Item(it, p.getString("texto", null).orEmpty(), p.getInt("segundos", 60), p.getBoolean("som", true), p.getLong("em", 0), p.getString("visto", null))
        }
        val antes = listOfNotNull(antigo) + KeptNotices.read(p.getString("lista", null))
        val depois = f(antes.filter { ClockAge.of(it.at) <= VALIDADE_PENDENTE_MS })
        if (antigo != null || depois != antes) p.edit().clear().apply { if (depois.isNotEmpty()) putString("lista", KeptNotices.write(depois)) }.apply()
        return depois
    }

    private var abrindoGuardado = false   // o aviso guardado já foi pedido e a janela dele ainda não abriu

    /** Mostra o guardado mais antigo. O seguinte vem quando este fechar ([fechar]); com um aviso na tela, espera a vez. */
    private fun entregarGuardado(app: Context) {
        if (janela != null || abrindoGuardado) return
        val g = mudarGuardados(app) { it }.firstOrNull() ?: return
        // historico = false: o aviso já entrou na central quando chegou; entregar de novo o repetia lá com "(enviado às
        // 14:09)" (Sala, 18/11/2026: o mesmo "Aparelho novo na rede" duas vezes).
        val r = mostrar(app, app.getString(R.string.av_enviado_as, g.title, TimeText.clock(g.at)), g.text, g.seconds, g.sound,
            guardarSeApagada = false, historico = false, vistoId = g.seenId)
        when (r) {
            Resultado.SEM_ACESSIBILIDADE -> {}   // ficam guardados: [retomar] entrega quando o serviço voltar
            // A tela apagou de novo antes da entrega: espera a próxima, com o recado e a hora de chegada intactos (guardar
            // outra vez gravava "(enviado às…)" dentro do título e contava as 12 h do zero). Com a tela acesa é o modo
            // jogo: ficam só na central, como os que chegam durante o jogo.
            Resultado.DESCARTADO -> if (telaAcesa(app)) mudarGuardados(app) { emptyList() } else esperarTelaAcender(app)
            else -> {
                mudarGuardados(app) { l -> l - g }
                abrindoGuardado = true
                principal.post { abrindoGuardado = false }   // roda logo depois da abertura da janela, pedida pelo mostrar
            }
        }
    }

    // ---------------------------------------------------------------- janela

    /**
     * O aviso é a PÍLULA do sistema de design (dono, 10/11/2026: "gosto dela… só adapta"): a mesma pílula de vidro do
     * topo da HOME, do mesmo tamanho, no canto de baixo à direita (até 23/11/2026 ficava no de cima). Um formato só para
     * tudo que a TV avisa: Claude, chuva, recado, campainha, hora de dormir.
     *
     * Vidro sem desfoque: o Android só desfoca o que está atrás de uma janela de Activity (Window.setBackgroundBlurRadius);
     * esta é uma janela solta por cima de outro app, então o "vidro" é a tinta escura translúcida + fio claro, igual à
     * pílula da HOME (a mesma Estilo.vidro). Recado comprido ou com foto vira cartão de raio 16.
     */
    private fun abrirJanela(
        titulo: String, texto: String, segundos: Int, som: Boolean,
        imagem: android.graphics.Bitmap? = null, icone: android.graphics.drawable.Drawable? = null, vistoId: String? = null,
    ) {
        val svc = TvAccessibility.service ?: return
        fechar()   // um aviso por vez: o novo substitui o anterior
        fun dp(v: Int) = Estilo.dp(svc, v)
        val tela = svc.resources.displayMetrics
        val largura = (tela.widthPixels * 0.5).toInt()   // não tapa o filme: no máximo metade da largura (com 42% a frase de chuva quebrava em 2 linhas)

        // Mesma pílula do topo da HOME (dono, 10/11/2026: "deveria aparecer como uma pílula igual às outras"): 32 dp de
        // altura, ícone de 20 dp, uma linha só: "Chuva · 70% de chance…". O nome do aviso vem claro e forte, como o "27°"
        // da pílula do clima; a mensagem vem logo depois, no mesmo tamanho.
        // A Sofy (20/11/2026) fala por aqui com o corpo inteiro: 44 dp no lugar do ícone de 20 dp.
        val sofy = icone as? SofyDrawable
        val linha = android.text.SpannableStringBuilder().apply {
            append(titulo, object : android.text.style.MetricAffectingSpan() {   // TypefaceSpan(Typeface) só existe no Android 9+
                override fun updateDrawState(tp: android.text.TextPaint) { tp.typeface = Estilo.fonte(600) }
                override fun updateMeasureState(tp: android.text.TextPaint) { tp.typeface = Estilo.fonte(600) }
            }, 0)
            append("  ·  ")
            append(texto)
        }
        val msg = Estilo.texto(svc, Estilo.Papel.CORPO, "").apply {
            // Sem limite de linhas nem reticências (24/12/2026): o que alguém mandou aparece inteiro.
            text = linha; textSize = Estilo.Papel.LEGENDA.sp; includeFontPadding = false
        }
        var foto: android.widget.ImageView? = null
        val coluna = LinearLayout(svc).apply {
            orientation = LinearLayout.VERTICAL
            // WRAP_CONTENT escrito: o padrão da coluna é MATCH_PARENT, e aí quem dava a largura era o vizinho. O recado com
            // "❤ Vi" ou com foto ficava espremido na largura do "Aperte OK" (134 dp) ou da foto.
            addView(msg, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            // A dica do "❤ Vi" em letra maior que o recado: é para quem está no sofá enxergar o que fazer.
            if (vistoId != null) addView(Estilo.texto(svc, Estilo.Papel.CORPO, svc.getString(R.string.famc_ok_vi)).apply {
                textSize = 18f; typeface = Estilo.fonte(700); setTextColor(Estilo.ACENTO)
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = Estilo.dp(svc, 8) })
            if (imagem != null) addView(android.widget.ImageView(svc).apply {
                setImageBitmap(imagem); adjustViewBounds = true
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO   // a foto não tem texto; o leitor fala o aviso inteiro pela pílula (abaixo)
                maxHeight = (tela.heightPixels * 0.4).toInt()
                maxWidth = largura
                clipToOutline = true
                background = Estilo.fundo(svc, 0, Estilo.RAIO_PEQUENO)
                foto = this
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(Estilo.E1 + 4)
            })
        }
        val pilula = Estilo.pilula(svc, icone ?: Estilo.fundo(svc, Estilo.ACENTO, Estilo.RAIO), focavel = false).apply {
            // sem ícone: um ponto no acento, menor que o ícone (os 20 dp da pílula ficam para ícone de verdade)
            if (icone == null) (getChildAt(0).layoutParams as LinearLayout.LayoutParams).apply { width = dp(8); height = dp(8); marginEnd = dp(10) }
            if (sofy != null) (getChildAt(0).layoutParams as LinearLayout.LayoutParams).apply { width = dp(SOFY_DP); height = dp(SOFY_DP) }
            // Tinta mais densa que a da pílula da HOME (teste da noite, 25/11/2026): lá só há o fundo atrás; aqui a janela
            // flutua sobre texto e filme, e com 55% o cabeçalho da HOME aparecia através do aviso da Sofy (foto na Sala).
            background = Estilo.fundo(svc, AVISO_TINTA, Estilo.RAIO)
            addView(coluna, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        fun medir(max: Int) = pilula.measure(View.MeasureSpec.makeMeasureSpec(max, View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        medir(largura)
        // Uma linha = pílula. Recado comprido, em várias linhas, com foto ou com "OK: ❤ Vi" = cartão de raio 16.
        if (imagem != null || vistoId != null || msg.lineCount > 1) {
            msg.setLineSpacing(0f, 1.15f)
            pilula.background = Estilo.fundo(svc, AVISO_TINTA, Estilo.RAIO, Estilo.VIDRO_BORDA)
            pilula.setPaddingRelative(dp(14), dp(12), dp(16), dp(12))
            pilula.gravity = Gravity.TOP
            medir(largura)
        }
        // Alto demais para o espaço acima da fileira de baixo (letra grande, foto): a foto encolhe, depois o cartão alarga,
        // e só por último desce. O texto não é cortado em nenhum caso.
        val margem = dp(Estilo.MARGEM_LATERAL)
        val alturaMax = tela.heightPixels - dp(AVISO_Y_DP) - dp(Estilo.E2)
        foto?.let { f ->
            val sobra = pilula.measuredHeight - alturaMax
            if (sobra > 0) { f.maxHeight = (f.measuredHeight - sobra).coerceAtLeast(dp(FOTO_MIN_DP)); medir(largura) }
        }
        for (l in listOf((tela.widthPixels * 0.7).toInt(), tela.widthPixels - 2 * margem)) if (pilula.measuredHeight > alturaMax) medir(l)
        val p = WindowManager.LayoutParams(
            // A largura MEDIDA, não WRAP_CONTENT (24/12/2026): numa janela WRAP_CONTENT o Android tenta primeiro a largura
            // padrão de diálogo (config_prefDialogWidth, 440 dp nesta TV) e fica nela se ninguém reclamar. Um texto não
            // reclama, corta: "recado de teste D…" precisava de 452 dp e havia lugar para 480 (foto da Sala).
            pilula.measuredWidth, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            // Canto de BAIXO à direita (teste 100%, 23/11/2026): no canto de cima (y 84 dp) o aviso cobria a 1ª linha dos
            // detalhes da cruz, que subiram para lá, e o subtítulo de várias telas. Embaixo à direita a cruz não tem nada;
            // em outras telas cobre no máximo dicas por 5 s, nunca o texto que a pessoa está lendo.
            gravity = Gravity.BOTTOM or Gravity.END
            // Acima da fileira de cards de baixo (barra única, Configurações; revisor dos dados reais, 25/11/2026: em y 76 dp o
            // aviso tapava os cards 4-6 das Configurações). Ali sobra fundo na HOME e nas Configurações.
            x = margem; y = minOf(dp(AVISO_Y_DP), tela.heightPixels - pilula.measuredHeight - dp(Estilo.E2)).coerceAtLeast(0)
            windowAnimations = android.R.style.Animation_Toast   // entra e sai esmaecendo, como as notificações do sistema
        }
        try {
            svc.getSystemService(WindowManager::class.java).addView(pilula, p)
        } catch (e: Exception) {
            Log.w(TAG, "não consegui abrir a janela: ${e.safeSummary()}"); return
        }
        janela = pilula
        // Leitor de tela (08/12/2026): a janela é só overlay e não tem foco, então o TalkBack não fala sozinho. Quem não
        // vê a tela ficava sem saber do alarme ou da campainha (só o bipe). Fala uma vez, "Título. Texto"; sem leitor ligado não faz nada.
        pilula.post { pilula.announceForAccessibility("$titulo. $texto") }
        sofy?.start()   // toca o movimento da expressão uma vez (até 2,5 s) e para
        vistoAtual = vistoId
        if (som) bipar()
        val tempo = NoticeTime.seconds(segundos, titulo, texto)   // nunca menos do que leva para ler o texto inteiro
        fecharDepois = Runnable { fechar() }.also { principal.postDelayed(it, tempo * 1000L) }
        Log.i(TAG, "aviso na tela por ${tempo}s: $titulo")
    }

    /** 90% de tinta: sem desfoque possível nesta janela, é o que deixa o aviso legível sobre qualquer coisa. */
    internal const val AVISO_TINTA = 0xE6121212.toInt()

    private fun fechar() {
        fecharDepois?.let { principal.removeCallbacks(it) }
        fecharDepois = null
        janela?.let { j ->
            try { j.context.getSystemService(WindowManager::class.java).removeView(j) } catch (_: Exception) {}   // limpeza: se já estava fechado/solto, não muda nada
            val app = j.context.applicationContext
            principal.postDelayed({ entregarGuardado(app) }, 1000)   // há outro guardado? É a vez dele (se nada novo ocupou a tela)
        }
        janela = null
        vistoAtual = null
    }

    /** Dois bipes curtos no volume de notificação. Não pede o foco do áudio: o som do filme não pausa. */
    private fun bipar() {
        try {
            val t = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 70)
            t.startTone(ToneGenerator.TONE_PROP_BEEP2, 400)
            principal.postDelayed({ t.release() }, 1000)
        } catch (e: Exception) {
            Log.w(TAG, "sem som: ${e.safeSummary()}")   // alguns aparelhos não têm o gerador de tons; o aviso aparece mesmo assim
        }
    }
}
