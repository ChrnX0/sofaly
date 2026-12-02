package br.paulo.tvlauncher.weather

import android.content.Context
import android.util.Log
import br.paulo.tvlauncher.Http
import br.paulo.tvlauncher.TvNotice
import br.paulo.tvlauncher.home.IconeLinha
import br.paulo.tvlauncher.resources.R
import java.text.DateFormat
import java.util.Date

/**
 * Aviso OFICIAL de tempo severo (02/12/2026): o mesmo cartão por cima de qualquer tela do [AvisoChuva], mas com o
 * aviso do serviço meteorológico do país ("Tempestade · Alerta laranja, até 23:59"), só para quem está dentro da área
 * do aviso. Hoje o INMET (Brasil, [InmetAlerts]) e a NWS (EUA, [NwsAlerts]); MeteoAlarm só com cadastro de reutilizador (ver [OfficialAlerts]).
 *
 * Porquê: tempestade e chuva forte são o aviso que mais protege quem está em casa, e o órgão oficial sabe o que
 * modelo nenhum nosso sabe. Para quê: a casa fica sabendo na hora, sem abrir o Clima. Como: roda no relógio do
 * [AvisoChuva] (30 min, só com a tela acesa); a lista só é baixada se a casa está dentro da caixa do país da fonte
 * ([OfficialAlerts.inBrazil]); cada aviso sai uma vez (chave id+prazo em prefs). A fonte aparece no título do cartão.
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
        val parser: AlertSource, val url: (Double, Double) -> String, val vale: (Double, Double) -> Boolean,
        val userAgent: String = Http.USER_AGENT, val cabecalhos: Map<String, String> = emptyMap(),
    )

    private val fontes = listOf(
        Fonte(InmetAlerts, { _, _ -> INMET_URL }, OfficialAlerts::inBrazil),
        // A NWS exige um User-Agent que identifique o app: o padrão do Http ("Sofaly/1.0 (+https://sofaly.tv)", sem contato pessoal) serve.
        Fonte(NwsAlerts, { la, lo -> "https://api.weather.gov/alerts/active?point=${"%.4f".format(java.util.Locale.US, la)},${"%.4f".format(java.util.Locale.US, lo)}" },
            OfficialAlerts::inUnitedStates, cabecalhos = mapOf("Accept" to "application/geo+json")),
    )

    /** Chamado pelo relógio do aviso de chuva, fora da thread da tela. Devolve o que fez (log e comando adb). */
    fun verificar(ctx: Context): String {
        val app = ctx.applicationContext
        if (!ligado(app)) return "desligado"
        if (app.getSystemService(android.os.PowerManager::class.java)?.isInteractive == false) return "tela apagada"
        val ponto = Localizacao.atual(app) { Http.getText(it) } ?: return "sem localização"
        val fonte = fontes.firstOrNull { it.vale(ponto.lat, ponto.lon) } ?: return "sem fonte oficial para esta região"
        val json = try { Http.getText(fonte.url(ponto.lat, ponto.lon), readMs = 20_000, maxBytes = 8_000_000, userAgent = fonte.userAgent, headers = fonte.cabecalhos) } catch (e: Exception) { return "falhou: ${e.javaClass.simpleName}" }
            ?: return "sem resposta"
        val agora = System.currentTimeMillis()
        val ativos = OfficialAlerts.relevant(fonte.parser.parse(json), ponto.lat, ponto.lon, agora)
        val p = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val vistos = p.getStringSet("vistos", emptySet()) ?: emptySet()
        val aviso = OfficialAlerts.next(ativos, vistos) ?: return "sem aviso novo (${ativos.size} na área)"
        val r = mostrar(app, fonte.parser.name, aviso)
        if (r == TvNotice.Result.SHOWN) {
            // Só guarda os avisos que ainda valem: a lista não cresce para sempre.
            val vivos = ativos.map { OfficialAlerts.key(it) }.toSet()
            p.edit().putStringSet("vistos", (vistos intersect vivos) + OfficialAlerts.key(aviso)).apply()
        }
        Log.i(TAG, "${aviso.title} ${aviso.level}: ${r.word}")
        return "avisou ${aviso.title} ${aviso.level} (${r.word})"
    }

    fun mostrar(ctx: Context, fonte: String, a: OfficialAlert): TvNotice.Result {
        val nivel = ctx.getString(when (a.level) {
            AlertLevel.MINOR -> R.string.ao_nivel_minor
            AlertLevel.MODERATE -> R.string.ao_nivel_moderate
            AlertLevel.SEVERE -> R.string.ao_nivel_severe
            AlertLevel.EXTREME -> R.string.ao_nivel_extreme
        })
        val ate = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(a.endMs))
        return TvNotice.show(ctx, ctx.getString(R.string.ao_titulo, fonte), ctx.getString(R.string.ao_corpo, a.title, nivel, ate),
            SEGUNDOS_NA_TELA, sound = false, keepIfScreenOff = false, icon = IconeLinha(IconeLinha.Tipo.CHUVA))
    }
}
