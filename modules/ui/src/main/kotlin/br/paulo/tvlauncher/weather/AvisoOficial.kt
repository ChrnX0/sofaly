package br.paulo.tvlauncher.weather

import android.content.Context
import android.util.Log
import br.paulo.tvlauncher.Http
import br.paulo.tvlauncher.TvNotice
import br.paulo.tvlauncher.alarm.NaoPerturbe
import br.paulo.tvlauncher.home.IconeLinha
import br.paulo.tvlauncher.resources.R
import android.text.format.DateUtils

/**
 * Aviso OFICIAL de tempo severo (02/12/2026): o mesmo cartão por cima de qualquer tela do [AvisoChuva], mas com o
 * aviso do serviço meteorológico do país ("Tempestade · Alerta laranja, até 23:59"), só para quem está dentro da área
 * do aviso. Hoje o INMET (Brasil, [InmetAlerts]) e a NWS (EUA, [NwsAlerts]); MeteoAlarm só com cadastro de reutilizador (ver [OfficialAlerts]).
 *
 * Porquê: tempestade e chuva forte são o aviso que mais protege quem está em casa, e o órgão oficial sabe o que
 * modelo nenhum nosso sabe. Para quê: a casa fica sabendo na hora, sem abrir o Clima. Como: roda no relógio do
 * [AvisoChuva] (30 min, só com a tela acesa); a lista só é baixada se a casa está dentro da caixa do país da fonte
 * ([OfficialAlerts.inBrazil]); cada aviso sai uma vez (chave aviso+prazo em prefs, [OfficialAlerts.key]). A fonte aparece no título do cartão.
 */
object AvisoOficial {
    private const val TAG = "TvLauncher.Oficial"
    private const val PREFS = "aviso_oficial"
    private const val SEGUNDOS_NA_TELA = 25
    // Cada aviso do INMET traz um ícone em base64 (~50 KB): 5 avisos = 270 KB. Em dia de tempestade pode passar dos 4 MB padrão.
    private const val INMET_URL = "https://apiprevmet3.inmet.gov.br/avisos/ativos"

    fun ligado(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("ligado", true)
    fun definirLigado(ctx: Context, sim: Boolean) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("ligado", sim).apply()
    }

    /** Uma fonte: de onde baixar, de qual região vale, e como entender a resposta. */
    private class Fonte(
        val parser: AlertSource, val url: (Double, Double) -> String, val vale: (Double, Double, String) -> Boolean,
        val userAgent: String = Http.USER_AGENT, val cabecalhos: Map<String, String> = emptyMap(),
    )

    private val fontes = listOf(
        Fonte(InmetAlerts, { _, _ -> INMET_URL }, { la, lo, _ -> OfficialAlerts.inBrazil(la, lo) }),
        // A NWS exige um User-Agent que identifique o app: o padrão do Http ("Sofaly/1.0 (+https://sofaly.tv)", sem contato pessoal) serve.
        // O ponto vai com 2 casas ([NwsAlerts.url]) e só de TV com fuso dos EUA (ou sem fuso que diga o país): Canadá e
        // México ficavam dentro da caixa e mandavam o ponto da casa a cada 30 min para nada.
        Fonte(NwsAlerts, NwsAlerts::url, OfficialAlerts::inUnitedStates, cabecalhos = mapOf("Accept" to "application/geo+json")),
    )

    /** Chamado pelo relógio do aviso de chuva, fora da thread da tela. Devolve o que fez (log e comando adb). */
    fun verificar(ctx: Context): String {
        val app = ctx.applicationContext
        if (!ligado(app)) return "desligado"
        if (app.getSystemService(android.os.PowerManager::class.java)?.isInteractive == false) return "tela apagada"
        val ponto = Localizacao.atual(app) { Http.getText(it) } ?: return "sem localização"
        val fuso = java.util.TimeZone.getDefault().id
        val fonte = fontes.firstOrNull { it.vale(ponto.lat, ponto.lon, fuso) } ?: return "sem fonte oficial para esta região"
        val json = try { Http.getText(fonte.url(ponto.lat, ponto.lon), readMs = 20_000, maxBytes = 8_000_000, userAgent = fonte.userAgent, headers = fonte.cabecalhos) } catch (e: Exception) { return "falhou: ${e.javaClass.simpleName}" }
            ?: return "sem resposta"
        val agora = System.currentTimeMillis()
        val ativos = OfficialAlerts.relevant(fonte.parser.parse(json), ponto.lat, ponto.lon, agora)
        val p = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val vistos = p.getStringSet("vistos", emptySet()) ?: emptySet()
        val aviso = OfficialAlerts.next(ativos, vistos) ?: return "sem aviso novo (${ativos.size} na área)"
        val chave = OfficialAlerts.key(aviso)
        val naCentral = p.getStringSet("na_central", emptySet()) ?: emptySet()
        val r = mostrar(app, fonte.parser.name, aviso, repetido = chave in naCentral)
        // Só guarda os avisos que ainda valem: as listas não crescem para sempre.
        val vivos = ativos.map { OfficialAlerts.key(it) }.toSet()
        p.edit().putStringSet("na_central", (naCentral intersect vivos) + chave).apply {
            if (r == TvNotice.Result.SHOWN) putStringSet("vistos", (vistos intersect vivos) + chave)
        }.apply()
        Log.i(TAG, "${aviso.title} ${aviso.level}: ${r.word}")
        return "avisou ${aviso.title} ${aviso.level} (${r.word})"
    }

    /** Alerta oficial é dos que passam sempre pelo Não perturbe (filme, madrugada, visita): ver [NaoPerturbe]. */
    fun mostrar(ctx: Context, fonte: String, a: OfficialAlert, repetido: Boolean = false): TvNotice.Result {
        val nivel = ctx.getString(when (a.level) {
            AlertLevel.MINOR -> R.string.ao_nivel_minor
            AlertLevel.MODERATE -> R.string.ao_nivel_moderate
            AlertLevel.SEVERE -> R.string.ao_nivel_severe
            AlertLevel.EXTREME -> R.string.ao_nivel_extreme
        })
        return AvisoDoTempo.mostrar(ctx, ctx.getString(R.string.ao_titulo, fonte), corpo(ctx, a, nivel, System.currentTimeMillis()),
            SEGUNDOS_NA_TELA, IconeLinha.Tipo.CHUVA, repetido, NaoPerturbe.Tipo.ALERTA_OFICIAL)
    }

    /**
     * "Tempestade · Alerta laranja, até 23:59", ou com o começo e o dia quando precisa ([OfficialAlerts.timing]): aviso
     * que só começa amanhã dizia "até 23:59" e parecia ser hoje até meia-noite. Hora no 12/24 h da TV (DateUtils).
     */
    internal fun corpo(ctx: Context, a: OfficialAlert, nivel: String, agora: Long): String {
        val t = OfficialAlerts.timing(a, agora, java.time.ZoneId.systemDefault())
        val flags = DateUtils.FORMAT_SHOW_TIME or when (t.day) {
            OfficialAlerts.DayStyle.NONE -> 0
            OfficialAlerts.DayStyle.WEEKDAY -> DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY
            OfficialAlerts.DayStyle.DATE -> DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_NO_YEAR
        }
        fun hora(ms: Long) = DateUtils.formatDateTime(ctx, ms, flags)
        return when (t.span) {
            OfficialAlerts.Span.UNTIL -> ctx.getString(if (t.day == OfficialAlerts.DayStyle.NONE) R.string.ao_corpo else R.string.ao_corpo_ate_dia, a.title, nivel, hora(a.endMs))
            OfficialAlerts.Span.UNTIL_FURTHER_NOTICE -> ctx.getString(R.string.ao_corpo_sem_fim, a.title, nivel)
            OfficialAlerts.Span.FROM -> ctx.getString(R.string.ao_corpo_desde, a.title, nivel, hora(a.startMs))
            OfficialAlerts.Span.FROM_TO -> ctx.getString(R.string.ao_corpo_periodo, a.title, nivel, DateUtils.formatDateRange(ctx, a.startMs, a.endMs, flags))
        }
    }
}
