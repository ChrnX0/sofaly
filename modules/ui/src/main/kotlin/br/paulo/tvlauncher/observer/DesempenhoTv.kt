package br.paulo.tvlauncher.observer

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.FrameMetrics
import android.view.Window
import br.paulo.tvlauncher.Avisos
import br.paulo.tvlauncher.BuildConfig
import br.paulo.tvlauncher.observer.CompatibilidadeTv
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.home.MovimentoAdaptativo
import br.paulo.tvlauncher.privilege.TestMuteMark
import org.json.JSONObject

/**
 * A parte do Android da guarda de desempenho ([Desempenho]). A HOME liga o contador no onResume e desliga no onPause;
 * a cada pausa o que juntou vai para as prefs "desempenho" (versão atual e a anterior).
 *
 * O FrameMetrics entrega os números numa thread própria ([fio]), nunca na da tela: medir não pode deixar a HOME lenta.
 */
object DesempenhoTv {
    private const val PREFS = "desempenho"
    private val fio by lazy { HandlerThread("quadros").apply { start() } }
    private val trava = Any()
    private var parcial = Desempenho.Medida()
    private var ouvinte: Window.OnFrameMetricsAvailableListener? = null
    /** Instante (uptime) do onCreate de uma HOME nova; o 1º quadro depois dele dá o tempo de abertura. */
    @Volatile private var abriuEm = 0L

    fun criou() { abriuEm = SystemClock.uptimeMillis() }

    // ---- juiz do movimento (MovimentoAdaptativo, 18/11/2026): rodadas de quadros; pesada = a HOME desce um degrau.
    /** O que fazer quando uma rodada sai pesada (roda NESTA thread de quadros: quem põe aqui manda para a tela). */
    @Volatile var aoPesado: (() -> Unit)? = null
    /** Quando o último quadro da HOME ficou pronto (ns, relógio dos quadros): ver MovimentoAdaptativo.esperaMs. */
    private var prontoNs = 0L
    /** A tela esperou mais que isto (ms) pelo quadro: lento, duas batidas da tela perdidas (MovimentoAdaptativo.limiteQuadroMs). */
    @Volatile var limiteMs = MovimentoAdaptativo.limiteQuadroMs(60f)
    @Volatile private var contarDesde = 0L
    private var rodada = 0
    private var rodadaDesde = 0L   // o começo dela no relógio de parede (MeasureRun)
    /** Quadros por rodada do Observador: ~10 s de HOME animando a 60 quadros por segundo. */
    private const val OBS_RODADA = 600
    private var lentos = 0

    // ---- Observador: a mesma contagem, sempre (o juiz do movimento acima só conta enquanto pode descer um degrau).
    private var obsQuadros = 0
    private var obsLentos = 0
    // Como foi a rodada (#714, 30/11/2026): na Sala, testes de 5 jeitos davam ~1% de quadros acima do limite e o uso real
    // ~27%. Duração, os muito lentos e o pior quadro dizem se foi animação longa, aperto de memória ou um tranco.
    private var obsInicio = 0L
    private var obsDesde = 0L   // o mesmo começo no relógio de parede (MeasureRun)
    /** A rodada começou sem tela na ponta do HDMI (HdmiLink, #714). */
    private var obsSemTela = false
    private var obsMuitoLentos = 0
    private var obsPior = 0.0
    /** Quadros que passaram do prazo que o Android deu a eles; null antes do Android 12. Só vai para o [RoundLog]. */
    private var obsPerdidos: Int? = null
    // Custo fixo de cada quadro na RenderThread ("issue draw commands", #714): a rodada guarda o de cada quadro (µs).
    private val obsIssue = IntArray(OBS_RODADA)
    // Tempo só DENTRO da HOME (revisão do #761): a rodada soma visitas, e o tempo fora (2 h de Netflix) não pode entrar na
    // duração que separa animação longa de aperto de memória. Trecho = do 1º ao último quadro de uma visita.
    private var obsTempoFechado = 0L
    private var obsTrechoDesde = 0L
    private var obsUltimoQuadro = 0L
    /** A última rodada que virou sinal, em texto curto (vai no contexto do SLOW_HOME). */
    @Volatile var ultimaRodada: String = ""
        private set

    // ---- Trocas de mundo da barra (lição da caça #926/#966/#982): só os quadros DENTRO da animação da troca.
    /** Até quando (uptime) os quadros contam como troca de mundo; posto pela barra a cada troca animada. */
    @Volatile private var trocaAte = 0L
    private var trocaQuadros = 0
    private var trocaLentos = 0
    private var trocaInicio = 0L
    private var trocaDesde = 0L   // o mesmo começo no relógio de parede (MeasureRun)
    /** Quadros por rodada de trocas: ~25 trocas de ~0,5 s a 60 quadros por segundo. */
    private const val TROCA_RODADA = 720

    /** A barra começou a animar uma troca de mundo que dura [ms]. */
    fun trocouMundo(ms: Long) { trocaAte = SystemClock.uptimeMillis() + ms }

    private fun contarTroca(espera: Double, agora: Long, app: Context) {
        if (agora > trocaAte) return
        if (trocaQuadros == 0) { trocaInicio = agora; trocaDesde = System.currentTimeMillis() }
        trocaQuadros++
        if (espera > limiteMs) trocaLentos++
        if (trocaQuadros < TROCA_RODADA) return
        val pct = (trocaLentos * 100L / trocaQuadros).toInt()
        val aquecendo = Desempenho.aquecendo(trocaInicio, android.os.Process.getStartUptimeMillis())
        trocaQuadros = 0; trocaLentos = 0
        if (MeasureRunMark.touches(app, trocaDesde, System.currentTimeMillis())) return   // medida nossa, não uso da casa
        if (!aquecendo) Fundo.rodar("sofy-trocas") { if (contaParaSofy(app) && !HdmiLink.read(app).noScreen) SofyLessonsTv.switchRound(app, pct) }
    }

    /**
     * Versão recém-instalada ainda sem AOT, e os primeiros minutos depois de a TV ligar, não entram nas lições de lentidão
     * (SofyLessons.roundCounts). Roda em Fundo.
     */
    private fun contaParaSofy(app: Context): Boolean = runCatching {
        val agora = System.currentTimeMillis()
        val desde = agora - app.packageManager.getPackageInfo(app.packageName, 0).lastUpdateTime
        val ligou = runCatching { SofyLessons.sinceTvOn(SofyBusTv.events(app), agora) }.getOrDefault(Long.MAX_VALUE)
        SofyLessons.roundCounts(ObserverTv.aotState(app), desde, ligou)
    }.getOrDefault(true)

    /** A versão já roda compilada (ou passou um dia): a rodada vira SLOW_HOME (Desempenho.viraSinal, #714). Roda em Fundo. */
    private fun viraSinal(app: Context): Boolean = runCatching {
        val desde = System.currentTimeMillis() - app.packageManager.getPackageInfo(app.packageName, 0).lastUpdateTime
        Desempenho.viraSinal(ObserverTv.aotState(app), desde)
    }.getOrDefault(true)

    /** Guarda a rodada com as duas contagens ([RoundLog]); não decide nada. Roda em Fundo. */
    @Synchronized private fun registrar(app: Context, r: RoundLog.Round) {
        runCatching {
            val p = prefs(app)
            p.edit().putString("rodadas", RoundLog.add(p.getString("rodadas", null).orEmpty(), r)).apply()
        }
    }

    /** `EXTRAS --es o rodadas`: as últimas rodadas, da mais nova para a mais velha. */
    fun rodadas(ctx: Context): String = RoundLog.json(prefs(ctx).getString("rodadas", null).orEmpty()).toString()

    private fun julgar(ms: Double, espera: Double, issueUs: Int, perdeuPrazo: Boolean?, app: Context) {
        if (SystemClock.uptimeMillis() < contarDesde) return   // montar a tela não conta
        val agora = SystemClock.uptimeMillis()
        contarTroca(espera, agora, app)
        if (obsQuadros == 0) { obsInicio = agora; obsDesde = System.currentTimeMillis(); obsSemTela = HdmiLink.read(app).noScreen }
        if (obsTrechoDesde == 0L) obsTrechoDesde = agora
        obsUltimoQuadro = agora
        if (obsQuadros < OBS_RODADA) obsIssue[obsQuadros] = issueUs
        obsQuadros++
        if (espera > limiteMs) obsLentos++
        if (espera > 2 * limiteMs) obsMuitoLentos++
        if (ms > obsPior) obsPior = ms
        if (perdeuPrazo != null) obsPerdidos = (obsPerdidos ?: 0) + if (perdeuPrazo) 1 else 0
        if (obsQuadros >= OBS_RODADA) {
            val duracao = obsTempoFechado + agora - obsTrechoDesde
            val resumo = Desempenho.resumoRodada(obsQuadros, obsLentos, obsMuitoLentos, obsPior, duracao)
            // Lição da caça (#714): a mediana do custo fixo da rodada vai para a Sofy comparar com as anteriores.
            val mediana = obsIssue.copyOf(obsQuadros.coerceAtMost(OBS_RODADA)).sorted().let { it[it.size / 2] }
            val crua = RoundLog.Round(System.currentTimeMillis(), obsQuadros, obsLentos, obsPerdidos, obsPior.toInt(), mediana,
                (duracao / 1000).toInt(), "", "", false)
            // Medida em andamento (MeasureRun, 23/12/2026): a rodada fica no registro e não vira alerta nem lição de lentidão.
            val medindo = MeasureRunMark.touches(app, obsDesde, crua.at)
            fun guardarRodada(estado: String) = registrar(app, crua.copy(motion = MovimentoAdaptativo.naTv(app).name, state = estado,
                test = medindo || TestMuteMark.active(app)))
            // Arranque do processo (versão nova, reinício): não vira sinal (Desempenho.aquecendo, #714).
            if (Desempenho.aquecendo(obsInicio, android.os.Process.getStartUptimeMillis())) {
                ultimaRodada = "aquecimento: $resumo"
                Fundo.rodar("rodada") { guardarRodada("warm") }
            } else {
                val pct = obsLentos * 100L / obsQuadros
                val semTela = obsSemTela
                Fundo.rodar("sofy-quadros") {
                    if (medindo) { ultimaRodada = "medida em andamento: $resumo"; guardarRodada("measuring"); return@rodar }
                    // Versão recém-instalada ainda sem a nossa compilação AOT: interpretada, não vira SLOW_HOME (#714, 03/12).
                    if (!viraSinal(app)) { ultimaRodada = "sem AOT: $resumo"; guardarRodada("no_aot"); return@rodar }
                    // Sem tela na ponta do HDMI (TV em standby, #714, 22/12/2026) os quadros atrasam e ninguém os vê: 3 dos 5
                    // alarmes de um dia na Sala eram assim. No começo OU no fim: a LG conecta uns 30 s depois de acordar.
                    if (semTela || HdmiLink.read(app).noScreen) { ultimaRodada = "sem tela HDMI: $resumo"; guardarRodada("no_display"); return@rodar }
                    ultimaRodada = resumo
                    guardarRodada("ok")
                    ObserverStore.onPublish(ObserverCore.Signal.SLOW_FRAMES_PCT, pct)
                    if (contaParaSofy(app)) SofyLessonsTv.drawRound(app, mediana, pct.toInt())
                }
            }
            zerarRodadaObs()
        }
        val acao = aoPesado ?: return
        if (rodada == 0) rodadaDesde = System.currentTimeMillis()
        rodada++
        if (espera > limiteMs) lentos++
        if (rodada < MovimentoAdaptativo.AMOSTRA) return
        val pesada = MovimentoAdaptativo.pesado(lentos, rodada)
        rodada = 0; lentos = 0
        // Lentidão que ninguém vê não tira movimento da HOME: nem sem tela no HDMI, nem a de uma medida nossa (as rajadas de
        // 22/12/2026 deixaram a Sala no nível econômico por 7 dias).
        if (pesada && !HdmiLink.read(app).noScreen && !MeasureRunMark.touches(app, rodadaDesde, System.currentTimeMillis())) acao()
    }

    private fun zerarRodadaObs() {
        obsQuadros = 0; obsLentos = 0; obsMuitoLentos = 0; obsPior = 0.0; obsPerdidos = null
        obsTempoFechado = 0L; obsTrechoDesde = 0L; obsUltimoQuadro = 0L
    }

    /** Saiu da HOME: o trecho desta visita entra no tempo da rodada (até o último quadro) e o relógio para. */
    private fun fecharTrechoObs() {
        if (obsTrechoDesde != 0L) obsTempoFechado += obsUltimoQuadro - obsTrechoDesde
        obsTrechoDesde = 0L
    }

    fun ligar(a: Activity) {
        RenderHint.ligar(a)
        if (ouvinte != null) return
        val app = a.applicationContext
        contarDesde = SystemClock.uptimeMillis() + MovimentoAdaptativo.IGNORAR_INICIO_MS
        val o = Window.OnFrameMetricsAvailableListener { _, m, _ ->
            CompatibilidadeTv.quadroDaHome(app)   // relatório de compatibilidade: 1º quadro depois da tela acender
            RenderHint.quadro(m)   // CPU mais rápida para os quadros da HOME (Android 12+)
            val duracao = m.getMetric(FrameMetrics.TOTAL_DURATION)
            val ms = duracao / 1_000_000.0
            val pedido = m.getMetric(FrameMetrics.INTENDED_VSYNC_TIMESTAMP)
            val espera = MovimentoAdaptativo.esperaMs(pedido, duracao, prontoNs)
            prontoNs = pedido + duracao
            val abriu = abriuEm
            val perdeuPrazo = if (android.os.Build.VERSION.SDK_INT < 31) null else m.getMetric(FrameMetrics.DEADLINE).let { prazo ->
                if (prazo <= 0) null else m.getMetric(FrameMetrics.TOTAL_DURATION) > prazo }
            julgar(ms, espera, (m.getMetric(FrameMetrics.COMMAND_ISSUE_DURATION) / 1_000).toInt().coerceAtLeast(0), perdeuPrazo, app)
            synchronized(trava) {
                parcial.quadro(ms)
                if (abriu != 0L) {
                    abriuEm = 0L
                    StartupTrace.partesDoQuadro(m)   // em que fase do 1º quadro foi o tempo (animação, layout, desenho, sync)
                    StartupTrace.primeiroQuadro()   // a abertura a frio em etapas termina aqui (só a primeira conta)
                    val abertura = (SystemClock.uptimeMillis() - abriu).toInt()
                    parcial.abertura(abertura)
                    // Experimento noturno da Sofy (ideia 36): cada abertura da HOME mede a noite que passou.
                    Fundo.rodar("sofy-experiment") { runCatching { SofyLearnTv.homeOpened(app, abertura) } }
                }
            }
        }
        try { a.window.addOnFrameMetricsAvailableListener(o, Handler(fio.looper)); ouvinte = o } catch (_: Exception) {} // medição de desempenho é opcional; sem ela o app roda igual
    }

    fun desligar(a: Activity) {
        RenderHint.desligar()   // fora da HOME o sistema não segura a CPU alta por nós
        val o = ouvinte ?: return
        ouvinte = null
        // Quadro de antes da saída (a animação de abrir o app) pode chegar à thread dos quadros DEPOIS do fecharTrechoObs()
        // e reabrir o trecho: a próxima visita somaria o tempo fora da HOME (revisão do #764). Fechado, nada conta até o
        // próximo ligar(), que volta a marcar o início.
        contarDesde = Long.MAX_VALUE
        try { a.window.removeOnFrameMetricsAvailableListener(o) } catch (_: Exception) {} // limpeza: se o ouvinte já foi solto, não há o que fazer
        // Rodada começada no aquecimento do processo e não fechada: sem zerar, ela terminaria horas depois e seria jogada
        // fora como aquecimento. Só essa é zerada: as outras seguem somando visitas curtas à HOME (uma ida de 5-10 s
        // nunca chega a 600 quadros sozinha; revisão 30/11/2026). Na thread dos quadros, a mesma do julgar().
        Handler(fio.looper).post {
            if (obsQuadros > 0 && Desempenho.aquecendo(obsInicio, android.os.Process.getStartUptimeMillis())) zerarRodadaObs()
            else fecharTrechoObs()
        }
        val juntou = synchronized(trava) { parcial.also { parcial = Desempenho.Medida() } }
        if (juntou.total == 0 && juntou.aberturas.isEmpty()) return
        val app = a.applicationContext
        Fundo.rodar("desempenho") { runCatching { guardar(app, juntou) } }
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Synchronized
    private fun guardar(ctx: Context, juntou: Desempenho.Medida) {
        val p = prefs(ctx)
        val versao = BuildConfig.VERSION_CODE.toLong()
        val atual = Desempenho.deJson(p.getString("atual", null)?.let { runCatching { JSONObject(it) }.getOrNull() })
        val versaoGuardada = p.getLong("versao_atual", 0L)
        val e = p.edit()
        val medida = if (versaoGuardada == versao) atual else {
            // Versão nova: a atual vira a "anterior" (se tinha quadros de verdade) e a contagem recomeça.
            if (versaoGuardada != 0L && atual.total >= Desempenho.MIN_QUADROS) {
                e.putString("anterior", Desempenho.paraJson(atual).toString()).putLong("versao_anterior", versaoGuardada)
            }
            e.putLong("versao_atual", versao).putBoolean("alertou", false)
            Desempenho.Medida()
        }
        medida.somar(juntou)
        e.putString("atual", Desempenho.paraJson(medida).toString()).apply()
        conferir(ctx)
    }

    /** Compara e, se piorou, avisa uma vez por versão (painel > Saúde e celular). */
    private fun conferir(ctx: Context) {
        val p = prefs(ctx)
        if (p.getBoolean("alertou", false)) return
        val c = comparacao(ctx) ?: return
        if (!c.piorou) return
        p.edit().putBoolean("alertou", true).apply()
        Avisos.enviar(ctx, Avisos.Tipo.DESEMPENHO, ctx.getString(R.string.ds_lento_titulo),
            ctx.getString(R.string.ds_lento_texto, p.getLong("versao_atual", 0), c.p90Agora, c.p90Antes, c.porcento))
    }

    private fun medidas(ctx: Context): Pair<Desempenho.Medida, Desempenho.Medida> {
        val p = prefs(ctx)
        fun ler(k: String) = Desempenho.deJson(p.getString(k, null)?.let { runCatching { JSONObject(it) }.getOrNull() })
        return ler("anterior") to ler("atual")
    }

    /** As aberturas da HOME (ms) por versão: a anterior e a atual (guarda de cada versão da Sofy, ideia 5). */
    fun aberturasPorVersao(ctx: Context): List<Pair<Long, List<Int>>> {
        val p = prefs(ctx)
        val (a, b) = medidas(ctx)
        return listOf(p.getLong("versao_anterior", 0L) to a.aberturas.toList(), p.getLong("versao_atual", 0L) to b.aberturas.toList())
    }

    /** Mediana do tempo de abertura da HOME na versão atual (relatório de compatibilidade). Null sem medida. */
    fun aberturaMediana(ctx: Context): Int? = Desempenho.mediana(medidas(ctx).second.aberturas)

    /** Para o Sentry: (quadro lento de agora, o da versão anterior) só se a versão atual piorou; senão null. */
    fun lentoParaSentry(ctx: Context): Pair<Int, Int>? = comparacao(ctx)?.takeIf { it.piorou }?.let { it.p90Agora to it.p90Antes }

    fun comparacao(ctx: Context): Desempenho.Comparacao? = medidas(ctx).let { (a, b) -> Desempenho.comparar(a, b) }

    /** Para o painel (Extras) e o MCP. */
    fun json(ctx: Context): JSONObject {
        val p = prefs(ctx)
        val (ant, atu) = medidas(ctx)
        val c = Desempenho.comparar(ant, atu)
        return JSONObject()
            .put("atual", Desempenho.resumo(p.getLong("versao_atual", 0), atu))
            .put("anterior", if (ant.total > 0) Desempenho.resumo(p.getLong("versao_anterior", 0), ant) else JSONObject.NULL)
            .put("piorou", c?.piorou ?: false)
            .put("situacao", when {
                c == null -> "medindo (precisa de ${Desempenho.MIN_QUADROS} quadros em cada versão)"
                c.piorou -> "mais lenta: quadro lento ${c.p90Agora} ms, era ${c.p90Antes} ms"
                else -> "igual ou mais rápida: quadro lento ${c.p90Agora} ms, era ${c.p90Antes} ms"
            })
    }
}
