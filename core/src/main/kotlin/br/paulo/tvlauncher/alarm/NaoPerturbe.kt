package br.paulo.tvlauncher.alarm

import br.paulo.tvlauncher.ClockAge
import br.paulo.tvlauncher.optText
import org.json.JSONArray
import org.json.JSONObject

/**
 * Não perturbe (elevação 11.4, onda 1, 17/11/2026): a regra, pura (NaoPerturbeTest). A parte Android é o
 * NaoPerturbeTv; quem decide se um aviso passa é o AvisoTv.mostrar.
 *
 * Durante um FILME (Extras.Chave.NAO_PERTURBE_FILME, ligada de fábrica) e, com a chave geral (NAO_PERTURBE, desligada de fábrica), de MADRUGADA ou com VISITA
 * os avisos comuns esperam numa fila e voltam num resumo só ("Enquanto você assistia: 3 avisos") quando o motivo
 * acaba. Passam sempre: despertador, campainha, alerta oficial e as regras da casa (hora de dormir, tempo de tela).
 * Confirmação curta do que a própria pessoa pediu (historico = false) também passa: ela está esperando a resposta.
 */
object NaoPerturbe {
    enum class Motivo { FILME, MADRUGADA, VISITA }
    enum class Tipo { COMUM, ALARME, CAMPAINHA, ALERTA_OFICIAL, REGRA, SEGURANCA }

    const val MADRUGADA_INICIO_MIN = 23 * 60
    const val MADRUGADA_FIM_MIN = 7 * 60
    const val MAX_FILA = 20
    /** Aviso guardado há mais que isso já não serve no resumo (recado da véspera). */
    const val VALIDADE_MS = 12 * 3_600_000L

    /** Apps em que a pessoa está vendo um filme ou série (além do nosso player de filmes). */
    val APPS_FILME = setOf(
        "com.netflix.ninja", "com.amazon.amazonvideo.livingroom", "com.disney.disneyplus", "com.wbd.stream", "com.hbo.hbonow",
        "com.globo.globotv", "com.apple.atve.androidtv.appletv", "com.google.android.youtube.tv", "com.google.android.youtube.tvunplugged",
        "tv.pluto.android", "com.paramount.plus", "com.crunchyroll.crunchyroid", "com.mubi", "br.com.telecine.play",
    )

    fun passa(t: Tipo): Boolean = t != Tipo.COMUM

    fun madrugada(minutoDoDia: Int, inicio: Int = MADRUGADA_INICIO_MIN, fim: Int = MADRUGADA_FIM_MIN): Boolean =
        if (inicio <= fim) minutoDoDia in inicio until fim else minutoDoDia >= inicio || minutoDoDia < fim

    /** Por que segurar agora (null = não segura). Filme primeiro: é o motivo que a pessoa reconhece no resumo. */
    /** [inicio]/[fim] = a noite da casa (NoiteCasa, Brainstorm 26/11 item 12); antes o 23h-7h era fixo. */
    /** [ligado] = chave geral (madrugada e visita; desligada de fábrica). [filmeLigado] = chave só do filme (ligada de fábrica,
     *  08/12/2026: pop-up comum no meio do filme atrapalha). Sem informar, o filme segue [ligado], como antes. */
    fun motivo(ligado: Boolean, filme: Boolean, minutoDoDia: Int, visita: Boolean,
               inicio: Int = MADRUGADA_INICIO_MIN, fim: Int = MADRUGADA_FIM_MIN, filmeLigado: Boolean = ligado): Motivo? = when {
        filme && filmeLigado -> Motivo.FILME
        !ligado -> null
        visita -> Motivo.VISITA
        inicio != fim && madrugada(minutoDoDia, inicio, fim) -> Motivo.MADRUGADA
        else -> null
    }

    data class Guardado(val titulo: String, val texto: String, val em: Long)

    /** Põe na fila (sem repetir o mesmo aviso; o mais novo fica), até [MAX_FILA]. */
    fun guardar(fila: List<Guardado>, g: Guardado): List<Guardado> =
        (fila.filterNot { it.titulo == g.titulo && it.texto == g.texto } + g).takeLast(MAX_FILA)

    /** O que ainda vale mostrar no resumo. */
    fun validos(fila: List<Guardado>, agora: Long): List<Guardado> = fila.filter { ClockAge.of(it.em, agora) < VALIDADE_MS }

    /** O texto do resumo: até 3 títulos, do mais novo para o mais velho, e "+N". */
    fun textoResumo(fila: List<Guardado>, mais: (Int) -> String): String {
        val l = fila.asReversed()
        val nomes = l.take(3).joinToString(" · ") { it.titulo }
        return if (l.size > 3) "$nomes · ${mais(l.size - 3)}" else nomes
    }

    fun texto(l: List<Guardado>): String = JSONArray().apply {
        l.forEach { put(JSONObject().put("t", it.titulo).put("x", it.texto).put("em", it.em)) }
    }.toString()

    fun ler(t: String?): List<Guardado> = runCatching {
        val a = JSONArray(t ?: return emptyList())
        // Item estragado é pulado sozinho (caça 02/12/2026): antes um só apagava todos os avisos guardados.
        (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { runCatching { Guardado(it.getString("t"), it.optText("x"), it.getLong("em")) }.getOrNull() } }
            .also { br.paulo.tvlauncher.observer.StoreSkips.skipped("held_notices", a.length() - it.size) }   // lição da Sofy
    }.getOrDefault(emptyList())
}
