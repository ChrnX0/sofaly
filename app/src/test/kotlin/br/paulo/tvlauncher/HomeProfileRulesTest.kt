package br.paulo.tvlauncher

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Abertura a frio da HOME compilada (08/12/2026). O baseline-prof.txt do uso real (04/12, #1434) lista métodos pelo nome
 * e pela classe de 04/12; a fase 5 da refatoração G tirou o corpo da HOME da MainActivity para dezenas de arquivos novos
 * (HomeCreate, HomeResumePause, HomeCrossRefresh...) que o perfil não conhecia (fora do AOT), e o
 * 1º quadro a frio ficou ~100 ms mais lento na Sala (612 -> 715 ms, 8 aberturas de cada). As regras com curinga abaixo
 * compilam todo o código da HOME, qualquer que seja o arquivo onde ele mora. Regenerar o perfil (docs/real-use-profile.md)
 * substitui o arquivo inteiro: este teste lembra de pôr as regras de volta.
 */
class HomeProfileRulesTest {
    @Test fun regrasDaHomeNoPerfil() {
        val perfil = listOf(File("src/main/baseline-prof.txt"), File("app/src/main/baseline-prof.txt")).first { it.exists() }
        val linhas = perfil.readLines().toSet()
        for (classe in REGRAS) {
            assertTrue("falta a classe $classe no baseline-prof.txt", "L$classe;" in linhas)
            assertTrue("faltam os métodos de $classe no baseline-prof.txt", "HSPL$classe;->**(**)**" in linhas)
        }
    }

    companion object {
        /** MainActivity e as classes internas, os arquivos Home*.kt do pacote raiz, o pacote home, o app, o observer e a cruz de Ouvir. */
        val REGRAS = listOf(
            "br/paulo/tvlauncher/MainActivity**",
            "br/paulo/tvlauncher/Home**",
            "br/paulo/tvlauncher/home/**",
            "br/paulo/tvlauncher/LauncherApp**",
            "br/paulo/tvlauncher/observer/**",
            // A cruz de Ouvir (Rádio, Podcasts): o perfil listava métodos de CruzOuvir pelo nome; a fase 5 levou parte dela
            // para CruzOuvirViews.kt (#1715), e este curinga mantém as duas compiladas.
            "br/paulo/tvlauncher/listen/CruzOuvir**",
            // Telas que a G partiu em arquivos novos em 09/12 (#1776, #1780, #1783 e antes): FilmesPosterMenu.kt,
            // FilmesFicha.kt, JogosTurma.kt, Ouvir*.kt viram classes ...Kt que o perfil não conhecia (buscarTurma, por
            // exemplo, estava no perfil em JogosActivity e saiu dele ao mudar de arquivo).
            "br/paulo/tvlauncher/Filmes**",
            "br/paulo/tvlauncher/Jogos**",
            "br/paulo/tvlauncher/Ouvir**",
            // PodcastsDescobrir.kt, PodcastsMenus.kt e PodcastsShelves.kt (fase 5) também saíram de PodcastsActivity.kt.
            "br/paulo/tvlauncher/Podcasts**",
            "br/paulo/tvlauncher/Series**",
            // AlarmesEditor.kt e AlarmesLista.kt (fase 5) saíram de AlarmesActivity.kt; o perfil nomeava AlarmesActivity$Lista.
            "br/paulo/tvlauncher/Alarmes**",
        )
    }
}
