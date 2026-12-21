package br.paulo.tvlauncher

import android.content.Context
import java.util.Locale

/**
 * Nome de país e idioma "da tela". Por que: com o idioma por app (Configurações do Sofaly ou
 * `cmd locale set-app-locales`) o `Locale.getDefault()` do processo pode ficar velho; o que vale é o
 * locale da Configuration do contexto, o mesmo que escolhe as strings.
 */
object CountryNames {
    /** Locale em uso pelo contexto (o primeiro da lista da Configuration). */
    fun locale(c: Context): Locale = c.resources.configuration.locales.get(0)

    /** Nome do país [codigo] (2 letras) escrito em [idioma]; vazio se não for um código. */
    fun nome(codigo: String, idioma: Locale): String =
        if (codigo.length != 2) "" else Locale("", codigo.uppercase()).getDisplayCountry(idioma)
}
