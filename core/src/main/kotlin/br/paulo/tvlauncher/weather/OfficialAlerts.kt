package br.paulo.tvlauncher.weather

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * Alertas OFICIAIS de tempo severo (02/12/2026, comparação com os rivais: o clima do Sofaly avisa chuva e calor que ele
 * mesmo calcula, mas não os avisos da defesa civil / serviço meteorológico do país).
 *
 * Porquê: tempestade, vento forte e chuva intensa são o aviso que mais protege quem está em casa; o órgão oficial
 * sabe de coisa que modelo nenhum nosso sabe (e a responsabilidade do aviso é dele, não nossa).
 * Para quê: o cartão por cima do app (como o [AvisoChuva]) e a previsão mostram "Tempestade, perigo, até 23:59" com o
 * que fazer, só para quem está dentro da área do aviso.
 * Como: uma [AlertSource] por país entende o JSON do órgão e devolve [OfficialAlert] iguais para todos; [OfficialAlerts]
 * filtra pelo ponto da casa (polígono) e pelo tempo. Lógica pura (sem rede nem Android), com teste em resposta real
 * gravada. Hoje só o INMET (Brasil); NWS (EUA) e MeteoAlarm (Europa) entram pela mesma interface.
 */
enum class AlertLevel { MINOR, MODERATE, SEVERE, EXTREME }

/** Um polígono do aviso: anel de fora e buracos, pontos como no GeoJSON ([longitude, latitude]). */
class AlertPolygon(private val outer: List<DoubleArray>, private val holes: List<List<DoubleArray>>) {
    fun contains(lat: Double, lon: Double): Boolean = inRing(outer, lat, lon) && holes.none { inRing(it, lat, lon) }

    private fun inRing(ring: List<DoubleArray>, lat: Double, lon: Double): Boolean {
        var dentro = false
        var j = ring.size - 1
        for (i in ring.indices) {
            val xi = ring[i][0]; val yi = ring[i][1]; val xj = ring[j][0]; val yj = ring[j][1]
            if ((yi > lat) != (yj > lat) && lon < (xj - xi) * (lat - yi) / (yj - yi) + xi) dentro = !dentro
            j = i
        }
        return dentro
    }
}

class OfficialAlert(
    val source: String,
    val id: String,
    val title: String,
    val level: AlertLevel,
    val startMs: Long,
    val endMs: Long,
    val risks: List<String>,
    val instructions: List<String>,
    val areas: List<AlertPolygon>,
    /** A fonte já filtrou pelo ponto da casa (NWS `?point=`) e não mandou o desenho da área: vale sem conferir polígono. */
    val preFiltered: Boolean = false,
) {
    fun covers(lat: Double, lon: Double): Boolean = preFiltered && areas.isEmpty() || areas.any { it.contains(lat, lon) }
}

/** Entende a resposta de um órgão oficial. Um aviso quebrado é pulado; o resto da lista segue. */
interface AlertSource {
    val name: String
    fun parse(json: String): List<OfficialAlert>
}

object OfficialAlerts {
    const val AHEAD_MS = 12L * 3_600_000L

    /**
     * Os avisos que valem para este ponto: dentro da área, ainda não acabaram e começam em até [aheadMs].
     * Do mais grave para o menos grave; empatando, o que começa primeiro.
     */
    fun relevant(all: List<OfficialAlert>, lat: Double, lon: Double, nowMs: Long, aheadMs: Long = AHEAD_MS): List<OfficialAlert> =
        all.filter { it.endMs >= nowMs && it.startMs <= nowMs + aheadMs && it.covers(lat, lon) }
            .sortedWith(compareByDescending<OfficialAlert> { it.level }.thenBy { it.startMs })

    /** Aviso que já saiu na tela não sai de novo: a chave muda se o órgão reeditar o prazo. */
    fun key(a: OfficialAlert) = "${a.source}:${a.id}:${a.endMs}"

    /**
     * O que mostrar agora no cartão: o mais grave, ainda não mostrado, de nível amarelo ou mais (o "aviso" simples,
     * [AlertLevel.MINOR], fica só na tela do Clima: cartão por cima do app é para o que protege). null = nada.
     */
    fun next(relevant: List<OfficialAlert>, shown: Set<String>): OfficialAlert? =
        relevant.firstOrNull { it.level >= AlertLevel.MODERATE && key(it) !in shown }

    /** O INMET só cobre o Brasil: fora dessa caixa nem vale baixar a lista (cada resposta tem centenas de KB). */
    fun inBrazil(lat: Double, lon: Double) = lat in -34.0..6.0 && lon in -74.5..-33.5

    /** NWS: estados, Alasca e Havaí (caixa folgada; fora dos EUA a NWS responde vazio ou erro, sem custo). */
    fun inUnitedStates(lat: Double, lon: Double) = lat in 17.5..72.0 && lon in -170.0..-64.0
}

/**
 * INMET (Brasil): https://apiprevmet3.inmet.gov.br/avisos/ativos, JSON público sem chave, `{"hoje":[...],"futuro":[...]}`.
 * Campos usados (conferidos em resposta real de 02/12/2026): id_aviso, id_sequencia (versão do aviso), descricao,
 * severidade ("Perigo Potencial" amarelo, "Perigo" laranja, "Grande Perigo" vermelho), data_inicio/hora_inicio e
 * data_fim/hora_fim (o dia vem como meia-noite UTC e a hora é a de Brasília), poligono (GeoJSON em texto), riscos,
 * instrucoes, encerrado. O campo `icone` (imagem em base64, quase 100 KB por aviso) é ignorado.
 */
object InmetAlerts : AlertSource {
    override val name = "INMET"
    private val BRASILIA: ZoneId = ZoneId.of("America/Sao_Paulo")

    override fun parse(json: String): List<OfficialAlert> {
        val raiz = runCatching { JSONObject(json) }.getOrNull() ?: return emptyList()
        val versoes = LinkedHashMap<String, Pair<Int, OfficialAlert>>()
        for (grupo in listOf("hoje", "futuro")) {
            val lista = raiz.optJSONArray(grupo) ?: continue
            for (i in 0 until lista.length()) {
                val o = lista.optJSONObject(i) ?: continue
                val seq = o.optInt("id_sequencia", 0)
                val aviso = runCatching { aviso(o) }.getOrNull() ?: continue
                // Mesmo aviso em "hoje" e "futuro", ou reenviado com sequência nova: vale a sequência mais alta.
                val antes = versoes[aviso.id]
                if (antes == null || seq >= antes.first) versoes[aviso.id] = seq to aviso
            }
        }
        return versoes.values.map { it.second }
    }

    private fun aviso(o: JSONObject): OfficialAlert? {
        if (o.optBoolean("encerrado", false)) return null
        val areas = areas(o.optString("poligono"))
        if (areas.isEmpty()) return null
        val inicio = momento(o.getString("data_inicio"), o.getString("hora_inicio"))
        val fim = momento(o.getString("data_fim"), o.getString("hora_fim"))
        return OfficialAlert(
            source = name, id = o.get("id_aviso").toString(), title = o.getString("descricao").trim(),
            level = nivel(o.optString("severidade")), startMs = inicio, endMs = fim,
            risks = textos(o.optJSONArray("riscos")), instructions = textos(o.optJSONArray("instrucoes")), areas = areas,
        )
    }

    internal fun nivel(severidade: String): AlertLevel {
        val s = severidade.lowercase()
        return when {
            "grande perigo" in s -> AlertLevel.EXTREME
            "potencial" in s -> AlertLevel.MODERATE
            "perigo" in s -> AlertLevel.SEVERE
            else -> AlertLevel.MINOR
        }
    }

    /** "2026-12-02T00:00:00.000Z" + "23:59" -> instante, lendo o dia como data e a hora como hora de Brasília. */
    private fun momento(dia: String, hora: String): Long =
        LocalDate.parse(dia.take(10)).atTime(LocalTime.parse(hora)).atZone(BRASILIA).toInstant().toEpochMilli()

    private fun textos(a: JSONArray?): List<String> =
        if (a == null) emptyList() else (0 until a.length()).map { a.optString(it).trim() }.filter { it.isNotEmpty() }

    private fun areas(geojson: String): List<AlertPolygon> =
        GeoAreas.fromGeometry(runCatching { JSONObject(geojson) }.getOrNull())
}

/** GeoJSON `Polygon` e `MultiPolygon` (o desenho da área do aviso) para [AlertPolygon]; qualquer outra coisa = vazio. */
object GeoAreas {
    fun fromGeometry(g: JSONObject?): List<AlertPolygon> {
        if (g == null) return emptyList()
        val c = g.optJSONArray("coordinates") ?: return emptyList()
        return when (g.optString("type")) {
            "Polygon" -> listOfNotNull(poligono(c))
            "MultiPolygon" -> (0 until c.length()).mapNotNull { c.optJSONArray(it)?.let(::poligono) }
            else -> emptyList()
        }
    }

    private fun poligono(an: JSONArray): AlertPolygon? {
        val aneis = (0 until an.length()).mapNotNull { an.optJSONArray(it)?.let(::anel) }
        return if (aneis.isEmpty()) null else AlertPolygon(aneis.first(), aneis.drop(1))
    }

    private fun anel(a: JSONArray): List<DoubleArray>? {
        val pts = (0 until a.length()).mapNotNull { i -> a.optJSONArray(i)?.let { p -> if (p.length() >= 2) doubleArrayOf(p.getDouble(0), p.getDouble(1)) else null } }
        return if (pts.size >= 3) pts else null
    }
}

/**
 * NWS (EUA): https://api.weather.gov/alerts/active?point=<lat>,<lon>, GeoJSON (conferido em resposta real de
 * 02/12/2026). Dados abertos, "livres para qualquer uso" segundo a documentação da NWS; exige um User-Agent que
 * identifique o app (sem chave). Campos: id, event, severity (Minor/Moderate/Severe/Extreme/Unknown), status,
 * messageType, onset ou effective, ends (pode ser null: vale expires), instruction, description. O desenho da área
 * pode faltar (geometry null, áreas por zona): com `?point=` a própria NWS já filtrou, então vale sem polígono.
 */
object NwsAlerts : AlertSource {
    override val name = "NWS"

    override fun parse(json: String): List<OfficialAlert> {
        val lista = runCatching { JSONObject(json).optJSONArray("features") }.getOrNull() ?: return emptyList()
        return (0 until lista.length()).mapNotNull { i -> lista.optJSONObject(i)?.let { runCatching { aviso(it) }.getOrNull() } }
    }

    private fun aviso(f: JSONObject): OfficialAlert? {
        val p = f.getJSONObject("properties")
        if (p.optString("status") != "Actual" || p.optString("messageType") == "Cancel") return null
        val inicio = hora(txt(p, "onset").ifEmpty { txt(p, "effective") }) ?: return null
        val fim = hora(txt(p, "ends").ifEmpty { txt(p, "expires") }) ?: return null
        val areas = GeoAreas.fromGeometry(f.optJSONObject("geometry"))
        return OfficialAlert(
            source = name, id = p.getString("id"), title = p.getString("event").trim(), level = nivel(p.optString("severity")),
            startMs = inicio, endMs = fim,
            risks = listOf(txt(p, "description").trim()).filter { it.isNotEmpty() },
            instructions = listOf(txt(p, "instruction").trim()).filter { it.isNotEmpty() },
            areas = areas, preFiltered = areas.isEmpty(),
        )
    }

    /** `"ends": null` na NWS é comum; o org.json do Android devolve o TEXTO "null" em optString, então confere antes. */
    private fun txt(o: JSONObject, k: String) = if (o.isNull(k)) "" else o.optString(k, "")

    internal fun nivel(s: String) = when (s) {
        "Extreme" -> AlertLevel.EXTREME
        "Severe" -> AlertLevel.SEVERE
        "Moderate" -> AlertLevel.MODERATE
        else -> AlertLevel.MINOR
    }

    private fun hora(s: String): Long? = runCatching { java.time.OffsetDateTime.parse(s).toInstant().toEpochMilli() }.getOrNull()
}
