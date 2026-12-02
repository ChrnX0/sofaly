package br.paulo.tvlauncher

import br.paulo.tvlauncher.home.AllAppsLayout
import br.paulo.tvlauncher.home.AppChannels
import br.paulo.tvlauncher.home.CrossRhythm
import br.paulo.tvlauncher.home.IconeCruz
import br.paulo.tvlauncher.home.LayoutHome
import br.paulo.tvlauncher.home.StripBackground
import br.paulo.tvlauncher.home.StripHome
import br.paulo.tvlauncher.player.VariantesCanal
import br.paulo.tvlauncher.settings.BackgroundStyle
import br.paulo.tvlauncher.settings.CardStyle
import br.paulo.tvlauncher.settings.ClockStyle
import br.paulo.tvlauncher.settings.FocusStyle
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Escolhas gravadas pela POSIÇÃO na lista (ordinal), nas prefs e nas cópias de segurança (caça 02/12/2026, ângulo
 * "atualização sobre versão antiga"). Mudar a ordem, ou tirar um item do meio, faz a TV atualizada ler outra escolha
 * sem aviso (quem tinha o relógio "24 h" passa a ver "12 h", o fundo "Serra" vira "Noite"). Acrescentar no FIM pode.
 * Precisa mesmo reordenar? Grave uma migração do número velho para o novo e só então mude a lista daqui.
 */
class OrdemGravadaTest {
    private fun fixa(nome: String, atual: List<Enum<*>>, gravada: List<String>) =
        assertEquals("$nome: a ordem gravada mudou (só acrescente no fim)", gravada, atual.take(gravada.size).map { it.name })

    @Test fun ordemDasEscolhasGravadasNaoMuda() {
        fixa("ClockStyle.Format", ClockStyle.Format.entries, listOf("AUTO", "H24", "H12", "H12_AMPM", "SECONDS"))
        fixa("ClockStyle.Color", ClockStyle.Color.entries, listOf("DEFAULT", "ORANGE", "CREAM", "AMBER", "TEAL"))
        fixa("CardStyle.Accent", CardStyle.Accent.entries, listOf("ORANGE", "AMBER", "TEAL", "SKY", "LILAC"))
        fixa("CardStyle.Corners", CardStyle.Corners.entries, listOf("SQUARE", "DEFAULT", "ROUND"))
        fixa("CardStyle.Glow", CardStyle.Glow.entries, listOf("OFF", "SOFT", "STRONG"))
        fixa("CardStyle.Size", CardStyle.Size.entries, listOf("SMALL", "DEFAULT", "LARGE"))
        fixa("BackgroundStyle.Tint", BackgroundStyle.Tint.entries, listOf("OFF", "SOFT", "STRONG", "SOLID"))
        fixa("BackgroundStyle.TintColor", BackgroundStyle.TintColor.entries, listOf("ACCENT", "NIGHT", "FOREST", "EMBER", "GRAPHITE"))
        fixa("BackgroundStyle.Blur", BackgroundStyle.Blur.entries, listOf("OFF", "SOFT", "STRONG"))
        fixa("BackgroundStyle.Fade", BackgroundStyle.Fade.entries, listOf("CUT", "SOFT", "SLOW"))
        fixa("CrossRhythm", CrossRhythm.entries, listOf("BEFORE", "TIGHT", "FRAMED", "AIRY"))
        fixa("AppChannels.Mode", AppChannels.Mode.entries, listOf("OFF", "COLUMN", "SHOWCASE"))
        fixa("StripBackground.Choice", StripBackground.Choice.entries, listOf("VALE", "SERRA", "NOITE", "THEME", "WEATHER"))
        fixa("AllAppsLayout.Mode", AllAppsLayout.Mode.entries, listOf("SHELVES", "FOLDERS", "LIBRARY"))
        fixa("StripHome.Format", StripHome.Format.entries, listOf("WIDE", "CLASSIC", "SQUARE", "LOGO", "GRID", "ROUND", "ONLY"))
        fixa("StripHome.Size", StripHome.Size.entries, listOf("SMALL", "MEDIUM", "LARGE"))
        fixa("StripHome.Gap", StripHome.Gap.entries, listOf("TIGHT", "NORMAL", "WIDE"))
        fixa("StripHome.Corners", StripHome.Corners.entries, listOf("SQUARE", "SOFT", "ROUND"))
        fixa("StripHome.Own", StripHome.Own.entries, listOf("WHITE", "GLASS", "DARK"))
        fixa("StripHome.Mood", StripHome.Mood.entries, listOf("COLOR", "GLOW", "TILE"))
        fixa("StripHome.WorldAnim", StripHome.WorldAnim.entries, listOf("SCENE", "LIGHT", "BOUNCE"))
        fixa("LayoutHome.IconeAppCruz", LayoutHome.IconeAppCruz.entries, listOf("BANNER", "REDONDO", "SOLTO"))
        fixa("IconeCruz.Estilo", IconeCruz.Estilo.entries,
            listOf("OBJETO", "SIMBOLO", "DUOTOM", "LINHA", "VINTAGE", "JOIA", "FOTO", "VINTAGE2", "AZULEJO"))
        fixa("FocusStyle", FocusStyle.entries, listOf("LINE", "VEIL", "BOX", "RING"))
        fixa("VariantesCanal.Nivel", VariantesCanal.Nivel.entries, listOf("SD", "SEM_MARCA", "HD", "FHD", "UHD"))
    }
}
