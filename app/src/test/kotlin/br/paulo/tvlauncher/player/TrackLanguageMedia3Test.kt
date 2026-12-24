package br.paulo.tvlauncher.player

import androidx.media3.common.Format
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/** O idioma da faixa como o player a entrega, com o Media3 de verdade (Robolectric: o Format usa android.text). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class TrackLanguageMedia3Test {
    /**
     * O Media3 troca o idioma da faixa antes de o app ver ("id" vira "ms-ind", "nb" vira "no-nob"). Com o Format de verdade,
     * a faixa na língua da TV tem de ser reconhecida em toda língua do app, venha com 2 ou 3 letras.
     */
    @Test fun faixaNoIdiomaDaTvDepoisDoMedia3() {
        for (l in listOf("ar", "cs", "da", "de", "el", "en", "es", "fi", "fr", "hi", "hu", "in", "it", "ja", "ko", "nb", "nl", "pl", "pt",
            "ro", "ru", "sv", "th", "tr", "uk", "vi", "zh", "hr", "sr", "bs", "iw", "nn")) {
            val tv = Idioma.idiomaDaTv(l)
            for (marca in listOf(l, Locale.forLanguageTag(l).isO3Language)) {
                val noPlayer = Format.Builder().setLanguage(marca).build().language
                assertTrue("TV $l ($tv), faixa $marca ($noPlayer)", Idioma.eDoIdioma(Idioma.Faixa(noPlayer), tv))
            }
        }
        // Norueguês é um só para a TV, e malaio não é indonésio.
        assertEquals("no", Idioma.idiomaDaTv("nb"))
        assertEquals("ms", Idioma.normalizar("may"))
        assertFalse(Idioma.eDoIdioma(Idioma.Faixa("ms"), "id"))
        assertFalse(Idioma.eDoIdioma(Idioma.Faixa("hbs-srp"), "hr"))
    }
}
