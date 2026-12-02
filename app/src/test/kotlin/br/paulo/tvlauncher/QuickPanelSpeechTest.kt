package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Test

/** O que o leitor de tela diz no painel rápido (QuickPanelSpeech; achados da Revisão na 483661, 02/12/2026). */
class QuickPanelSpeechTest {
    @Test fun separadorViraVirgulaESimboloSoltoSome() {
        assertEquals("Wi-Fi, Casa, Sinal bom", QuickPanelSpeech.phrase("Wi-Fi", "Casa", "Sinal bom"))
        assertEquals("Bluetooth", QuickPanelSpeech.phrase("Bluetooth", "", null, " · ", "—"))
        assertEquals("YouTube, agora", QuickPanelSpeech.phrase("YouTube", "·", "agora"))
    }

    @Test fun emojiNasPontasNaoELido() {
        assertEquals("Aparelho novo na rede", QuickPanelSpeech.clean("📶  Aparelho novo na rede"))
        assertEquals("Recado da família", QuickPanelSpeech.clean("❤️ Recado da família ❤"))
        assertEquals("", QuickPanelSpeech.clean("📷"))
        assertEquals("Sofaly, há 1 min, Aparelho novo na rede, Celular (192.168.0.9)",
            QuickPanelSpeech.phrase("Sofaly", "há 1 min", "📶  Aparelho novo na rede", "Celular (192.168.0.9)"))
    }

    @Test fun oMeioDoTextoFicaComoEsta() {
        assertEquals("22:00–06:00", QuickPanelSpeech.clean("22:00–06:00"))
        assertEquals("25° Sol", QuickPanelSpeech.clean("25° Sol"))
        assertEquals("Música · Rádio", QuickPanelSpeech.clean("  Música · Rádio  "))
    }

    @Test fun parteRepetidaNaoSeRepete() {
        assertEquals("Visita, Ligado", QuickPanelSpeech.phrase("Visita", "Ligado", "ligado"))
    }

    @Test fun secaoContada() {
        assertEquals("Recados · 2" to "Recados, 2", QuickPanelSpeech.counted("Recados", 2))
    }
}
