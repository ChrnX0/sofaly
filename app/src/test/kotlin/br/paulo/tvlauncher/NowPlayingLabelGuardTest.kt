package br.paulo.tvlauncher

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Caça 03/12/2026 (Sala): pausado, o "Continuar" da tela Podcasts seguia dizendo "● Tocando agora". O rótulo
 * "Tocando agora" de um item só vale enquanto toca de verdade: cada uso nas telas de Ouvir tem que olhar a pausa
 * (o pausado do serviço, ou o estado PLAYING de [br.paulo.tvlauncher.listen.EpisodeStatus]) na mesma expressão.
 */
class NowPlayingLabelGuardTest {
    private val telas = listOf("PodcastsActivity.kt", "PodcastsShelves.kt", "RadioActivity.kt", "RadioShelves.kt", "RadioSleepNoise.kt", "PodcastPlayerActivity.kt", "CruzOuvir.kt", "CruzOuvirNowPlaying.kt")

    @Test
    fun tocandoAgoraSoComAPausaConferida() {
        val semPausa = telas.flatMap { nome ->
            val linhas = CodeSource.file(nome).readLines()
            linhas.indices.filter { "R.string.ouv_tocando_agora" in linhas[it] }.filterNot { i ->
                // A linha do rótulo e as duas de cima (o "when" que escolhe) precisam falar da pausa.
                (maxOf(0, i - 2)..i).any { j -> Regex("pausad|PLAYING").containsMatchIn(linhas[j]) }
            }.map { "$nome:${it + 1}: ${linhas[it].trim()}" }
        }
        assertTrue("\"Tocando agora\" sem olhar a pausa:\n" + semPausa.joinToString("\n"), semPausa.isEmpty())
    }

    @Test
    fun pilulaDaHomePausadaNaoDizTocando() {
        // A pílula da HOME: o nome lido pelo leitor de tela também segue a pausa.
        val linhas = CodeSource.file("HomePills.kt").readLines().filter { "R.string.l75_pilula" in it }
        assertTrue(linhas.isNotEmpty())
        assertTrue(linhas.joinToString("\n"), linhas.all { "l75_pilula_paused" in it && "p.tocando" in it })
    }

    @Test
    fun porUltimoDaRadioERelidoQuandoAPilulaMuda() {
        // Defeito: o "Por último" do cartão Rádio vinha de continuarCruz.radio, lido só ao voltar à HOME; zapear pela pílula
        // deixava a estação anterior no texto. Quando o "tocando agora" muda, a HOME relê o ultima_radio.json e redesenha.
        val f = CodeSource.file("HomePills.kt").readText()
        val corpo = f.substringAfter("fun MainActivity.mostrarTocando(").substringBefore("if (p == null)")
        assertTrue("mostrarTocando relê o Continuar da cruz", "lerContinuarCruz()" in corpo && "atualizarCruz()" in corpo)
    }
}
