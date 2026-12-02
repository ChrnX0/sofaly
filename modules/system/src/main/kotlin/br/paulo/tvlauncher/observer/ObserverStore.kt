package br.paulo.tvlauncher.observer

import android.content.Context
import android.util.Log
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.family.Diario
import org.json.JSONObject

/**
 * O que os pedaços da Sofy leem e gravam do Observador (refatoração G, 01/12/2026): as prefs "observer", a caixa-preta
 * dos sinais, o registro de sombra, a fila de recados, o que ela aprende da casa e a linha de base. O juiz e o resto
 * da orquestração continuam no ObserverTv (no :app, decisão de 01/12); daqui para baixo os Sofy*Tv não precisam dele.
 *
 * Trava: quem grava "log" e "notes" aqui e no ObserverTv tem de usar o MESMO monitor (senão uma linha do registro se
 * perde). O CoreHooks aponta [lock] para o ObserverTv na partida do processo, antes de qualquer gravação.
 */
object ObserverStore {
    private const val TAG = "TvLauncher.Observer"
    const val PREFS = "observer"

    val blackBox = ObserverCore.BlackBox()

    /** Monitor compartilhado com o ObserverTv (ver o topo). */
    @Volatile var lock: Any = this

    /** Recado grave ou "agi e você vai sentir": avisa o celular (SofyTv.phone, no :app). Ligado no CoreHooks. */
    @Volatile var onUrgentNote: (Context) -> Unit = {}

    /** A Sofy decide onde contar um recado novo (SofyTv.present, no :app: na hora, na Ilha ou no resumo). Ligado no CoreHooks. */
    @Volatile var onPresent: (Context) -> Unit = {}

    /**
     * Antes de congelar um app (OnDemandTv): a foto das checagens do Observador (ObserverTv.beforeFreeze, ligado no
     * CoreHooks). Sem ele (testes JVM) não há foto e nenhum período de teste começa.
     */
    @Volatile var onBeforeFreeze: (Context) -> Map<ObserverTrial.Check, Boolean>? = { null }
    /** Publica uma medida no Observador (ObserverTv.publish, ligado no CoreHooks): o desempenho da HOME, por exemplo. */
    @Volatile var onPublish: (signal: ObserverCore.Signal, value: Long) -> Unit = { _, _ -> }

    /** Começa o período de teste do app congelado, comparando com a foto de antes (ObserverTv.startTrial). */
    @Volatile var onStartTrial: (ctx: Context, pkg: String, before: Map<ObserverTrial.Check, Boolean>) -> Unit = { _, _, _ -> }

    /** O relatório do Observador (ObserverTv.reportJson, no :app) para a ferramenta observer do MCP. Sem ligar, null. */
    @Volatile var reportJson: (ctx: Context, lines: Int) -> JSONObject? = { _, _ -> null }

    /** Pede à Sofy para contar o que estiver na fila ([onPresent]). Chamar fora de travas e da thread da tela. */
    fun present(ctx: Context) = onPresent(ctx)

    /**
     * Cada amostra do HistoricoRede (no :system) é a batida do Observador, que mora no ObserverTv (no :app, com o juiz).
     * Ligado no CoreHooks; sem ele (testes JVM) a amostra só vai para o histórico da rede.
     */
    @Volatile var onNetworkSample: (ctx: Context, internet: Boolean, latMs: Int, dbm: Int) -> Unit = { _, _, _, _ -> }

    /** Hora da semana (0 = domingo 0h) e hora do dia, no fuso da TV. */
    fun hours(at: Long): Pair<Int, Int> {
        val c = java.util.Calendar.getInstance().apply { timeInMillis = at }
        val h = c.get(java.util.Calendar.HOUR_OF_DAY)
        return ((c.get(java.util.Calendar.DAY_OF_WEEK) - 1) * 24 + h) to h
    }

    // ---------------------------------------------------------------- linha de base (fase 2)

    @Volatile var base: ObserverBaseline? = null

    fun baseline(p: android.content.SharedPreferences): ObserverBaseline =
        base ?: ObserverBaseline.fromJson(p.getString("baseline", null)?.let { runCatching { org.json.JSONObject(it) }.getOrNull() })
            .also { base = it }

    /** O normal desta casa para [signal] nesta hora da semana (linha de base), ou null se ainda não aprendeu. */
    fun normalOf(ctx: Context, signal: ObserverCore.Signal): Double? {
        val (hw, hd) = hours(System.currentTimeMillis())
        val b = base ?: runCatching { baseline(ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)) }.getOrNull()
        return b?.expected(signal, hw, hd)?.mean
    }

    // ---------------------------------------------------------------- o que a Sofy aprende da casa (24/11/2026)

    /**
     * Por quê: o Paulo (24/11/2026) quer que o que a Sofy aprende das pessoas viaje no backup automático; antes o hábito
     * morava em "observer", que fica fora do backup de propósito (leituras e recados são DESTA TV). Para quê: TV restaurada
     * ou trocada não recomeça do zero. Como: o que é da casa (hábito de uso por hora, o pico) mora em "sofy_learning", que
     * vai no [br.paulo.tvlauncher.backup.BackupCompleto]; o que é do aparelho (linha de base do hardware, registro, recados,
     * provas) continua em "observer". Na primeira leitura, o hábito antigo muda de casa uma vez.
     */
    @Volatile private var learningMoved = false

    /** O hábito de uso por hora, em memória (lido de [learning] na primeira vez). Quem aprende e grava é o ObserverTv. */
    @Volatile var habitCache: ObserverHabit? = null

    fun habit(ctx: Context): ObserverHabit = habitCache ?: ObserverHabit.fromJson(
        learning(ctx).getString("habit", null)?.let { runCatching { org.json.JSONObject(it) }.getOrNull() })
        .also { habitCache = it }

    /** Hora em que a manutenção da madrugada (e a sonda) começa: a mais quieta desta casa, ou 4h sem dados. */
    fun quietStart(ctx: Context): Int = habit(ctx.applicationContext).quietStart()

    fun learning(ctx: Context): android.content.SharedPreferences = synchronized(lock) {
        val app = ctx.applicationContext
        val l = app.getSharedPreferences("sofy_learning", Context.MODE_PRIVATE)
        if (!learningMoved) {
            learningMoved = true
            val old = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val e = l.edit(); val o = old.edit(); var moved = false
            for (k in LEARNING_KEYS) old.getString(k, null)?.let { v -> if (!l.contains(k)) e.putString(k, v); o.remove(k); moved = true }
            if (moved) { e.commit(); o.apply() }
        }
        l
    }

    private val LEARNING_KEYS = listOf("habit", "pico")

    // ---------------------------------------------------------------- registro e recados

    /** Uma linha de SOMBRA no registro (o que a Sofy faria, sem fazer): ex. "app_tip" da ficha viva dos apps. */
    fun logShadow(ctx: Context, event: String, why: String) = synchronized(lock) {
        val p = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val agora = System.currentTimeMillis()
        p.edit().putString("log", ObserverCore.appendLog(p.getString("log", null), ObserverCore.logEntry(agora, event, null, null, why, emptyMap()), agora)).apply()
    }

    /** Os recados que valem agora, do mais novo ao mais velho. Quem mostra escolhe a frase pelo [ObserverCore.Note.kind]. */
    fun notes(ctx: Context): List<ObserverCore.Note> {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        // Rede de segurança do dropCleared: recado de um estado que não está mais ativo não aparece (cobre a fila gravada
        // por uma versão anterior, que não tirava o recado quando o estado acabava).
        val ativos = p.getString("active", "").orEmpty().split(',').toSet()
        return ObserverCore.readNotes(p.getString("notes", null), System.currentTimeMillis())
            .filter { it.step != ObserverCore.Step.OBSERVED || it.kind.name in ativos }
    }

    /** adb (EXTRAS observer_notes, 25/11/2026): a fila crua, os estados ativos e quantos recados [notes] deixa passar. */
    fun notesRaw(ctx: Context): String {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val bruto = p.getString("notes", null)
        return "active=${p.getString("active", "")}\nlidos=${ObserverCore.readNotes(bruto, System.currentTimeMillis()).size} " +
            "visiveis=${notes(ctx).size}\nnotes=${bruto?.take(3000)}"
    }

    /** O rosto chama depois de mostrar um recado: ele não volta, e um novo do mesmo tipo pode entrar. */
    fun markSeen(ctx: Context, id: String) = synchronized(lock) {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        p.edit().putString("notes", ObserverCore.markSeen(p.getString("notes", null), id, System.currentTimeMillis())).apply()
    }

    /**
     * A Sofy agiu sozinha fora do juiz (o reparo do Wi-Fi do HistoricoRede): vai ao registro como "acted", ao Diário e à
     * fila de recados, e a Sofy decide onde contar ([onPresent]: na hora, na Ilha ou no resumo da manhã). Era o
     * ObserverTv.acted (refatoração G, 01/12/2026); a trava é a mesma ([lock], que o CoreHooks aponta para o ObserverTv).
     */
    fun acted(ctx: Context, kind: ObserverCore.Kind, minutes: Long, why: String) {
        val app = ctx.applicationContext
        val agora = System.currentTimeMillis()
        synchronized(lock) {
            val p = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val log = ObserverCore.appendLog(p.getString("log", null), ObserverCore.logEntry(agora, "acted", kind, ObserverCore.Severity.WARNING, why, blackBox.snapshot()), agora)
            val notes = ObserverCore.enqueue(p.getString("notes", null), ObserverCore.actedNote(kind, agora, minutes), agora)
            p.edit().putString("log", log).putString("notes", notes).commit()   // commit: o próximo passo pode ser reiniciar
        }
        runCatching { Diario.anotar(app, "tv", "Sofy: ${kind.name}", why) }
        SofyBusTv.emit(app, SofyBus.Source.SOFY, "acted_${kind.name.lowercase()}", detail = "$minutes min")
        Fundo.rodar { runCatching { present(app) } }
    }

    /** Um recado que não veio do juiz (pilha do controle, ...): entra na fila e a Sofy decide onde contar. */
    fun enqueueNote(ctx: Context, n: ObserverCore.Note) {
        val p = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val n2 = synchronized(lock) {
            val novo = ObserverCore.enqueue(p.getString("notes", null), n, n.at)
            p.edit().putString("notes", novo).apply()
            ObserverCore.readNotes(novo, System.currentTimeMillis()).size
        }
        Log.i(TAG, "recado na fila: ${n.typeKey} ${n.step} (fila=$n2)")
        // Grave ou "agi e você vai sentir": o celular fica sabendo mesmo quando ninguém chama a Sofy depois (ex.: PIN errado).
        if (n.severity == ObserverCore.Severity.CRITICAL || n.step == ObserverCore.Step.ACTED_FELT)
            Fundo.rodar { runCatching { onUrgentNote(ctx) } }
    }
}
