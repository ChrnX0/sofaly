package br.paulo.tvlauncher.player

// Os modelos das séries; a lógica fica em PlayerSeries.kt (Refatoração G, fase 5).

/**
 * Player universal, séries do Xtream (06/11/2026): catálogo, temporadas, episódios e "continuar de onde parou".
 * Só lógica pura (sem Android), testada em PlayerSeriesTest. Como nos filmes, nenhum endereço com senha é guardado:
 * o do episódio é montado na hora de tocar (urlEpisodio).
 */
data class Serie(
    val id: String,          // series_id
    val fonteId: String,
    val nome: String,
    val grupo: String = "",
    val capa: String = "",
    val nota: Float? = null,
    val ano: Int? = null,
    val atualizada: Long = 0, // last_modified (s): série com episódio novo sobe em "recentes"
    val tmdb: Int? = null,   // id do TMDB, quando a lista manda (InfoExterna, 14/11/2026)
) {
    val chave: String get() = "$fonteId:s$id"
}

data class Episodio(
    val id: String,          // id do episódio no servidor (vai no endereço)
    val temporada: Int,
    val numero: Int,
    val titulo: String,
    val extensao: String = "mp4",
    val sinopse: String = "",
    val duracaoMin: Int? = null,
) {
    fun chave(fonteId: String) = "$fonteId:e$id"
    val rotulo: String get() = "T${temporada}E${numero}"
}

data class FichaSerie(
    val sinopse: String = "",
    val elenco: String = "",
    val trailer: String = "",   // link do YouTube, vazio = não tem
    val genero: String = "",
    val temporadas: Map<Int, List<Episodio>> = emptyMap(),   // ordenadas por número
    val cenas: List<String> = emptyList(),   // imagens de cena (backdrop_path), para o card Séries da HOME
    val tmdb: Int? = null,   // tmdb_id da ficha do Xtream (InfoExterna)
)

/**
 * Quanto da série já foi visto (07/11/2026, "Assistidos" das séries): episódios vistos / total, calculado quando a ficha
 * abre (só ela tem a lista de episódios). `atualizada` = o last_modified da série naquela hora: se o servidor publicar
 * episódio novo depois, a série deixa de contar como "Finalizado" até a ficha abrir de novo.
 */
data class ProgressoSerie(
    val vistos: Int, val total: Int, val atualizada: Long,
    /** Quantos episódios e temporadas a série tinha quando foi concluída (0 = nunca concluída): base do "N episódios novos". */
    val concluidaCom: Int = 0, val temporadasConcluida: Int = 0,
    val temporadas: Int = 0,
)

/** Etiqueta da série nos Interesses e na grade (14/11/2026): verde "Concluída", amarela "Nova temporada"/"N episódios novos". */
sealed class EtiquetaSerie {
    object Concluida : EtiquetaSerie()
    object NovaTemporada : EtiquetaSerie()
    /** [quantos] = 0 quando o servidor avisou que mudou (last_modified) mas a ficha ainda não foi relida. */
    data class Novos(val quantos: Int) : EtiquetaSerie()
}

/** O último episódio que a pessoa abriu numa série (para o "continuar" sem baixar a ficha de todas). */
data class UltimoEpisodio(val episodioId: String, val temporada: Int, val numero: Int, val titulo: String, val extensao: String, val quando: Long)
