package br.paulo.tvlauncher

import java.util.Locale

/**
 * O código da língua como os serviços de fora o conhecem (24/12/2026).
 *
 * O Java antigo, e com ele o Android antigo, devolve em [Locale.getLanguage] três códigos aposentados há décadas: "in"
 * (indonésio), "iw" (hebraico) e "ji" (iídiche). O TMDB, o Trakt, o catálogo de podcasts e a transcrição só conhecem os de
 * hoje: numa TV em indonésio, que é uma das línguas do app, as fichas vinham em inglês e "Em alta" não achava os podcasts
 * do país. Todo código que sai do app (ou é comparado com um que veio de fora) passa por aqui. As pastas de recursos não:
 * `values-in` continua com o nome antigo, que é o que o Android procura.
 */
object LanguageCode {
    fun modern(code: String): String = when (val c = code.trim().lowercase(Locale.ROOT)) {
        "in" -> "id"
        "iw" -> "he"
        "ji" -> "yi"
        else -> c
    }

    /** A língua de [l] ("pt", "id"), "" se ela não diz. */
    fun of(l: Locale = Locale.getDefault()): String = modern(l.language)
}
