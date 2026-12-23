package br.paulo.tvlauncher

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Regras do Ouvir que só aparecem no código do serviço e das telas (caça de defeitos r27, grupo listen). */
class OuvirRegrasTest {
    private fun fonte(nome: String) = CodeSource.file(nome).readText()

    /** listen-2: um episódio escolhido na HOME (outro processo) chega por intent e tem de limpar a fila do Meu jornal. */
    @Test fun soATocarFilaGuardaAFila() {
        val src = fonte("OuvirServico.kt")
        assertFalse("onStartCommand não pode tratar todo episódio como da fila", "e != null -> tocarEp(e, intent.getLongExtra(\"inicio\", RETOMAR), daFila = true)" in src)
        assertTrue(src.contains("daFila = intent.getBooleanExtra(EXTRA_DA_FILA, false)"))
        assertTrue(src.contains("tocarEpisodio(ctx, l.first(), 0L, daFila = true)"))
    }

    /** listen-1: chegar ao "pular o fim" é fim (marca ouvido), mesmo antes dos 95%. */
    @Test fun pularOFimMarcaOuvido() {
        val src = fonte("OuvirServico.kt")
        assertTrue(src.contains("terminouEpisodio(pulouFim = true)"))
        assertTrue(fonte("OuvirEpisodio.kt").contains("Podcasts.fimDeVerdade(pos, dur, durDoPlayer, pulouFim)"))
    }

    /** listen-3: a leitura do foco não é "música": senão o serviço achava que outro app tocou e parava o som pausado. */
    @Test fun leituraDoFocoNaoContaComoMusica() {
        assertTrue(fonte("VozFoco.kt").contains("USAGE_ASSISTANCE_ACCESSIBILITY"))
    }

    /** 23/12/2026, Sala: o toque do timer contava como outro app e parava a rádio que ele tinha pausado. */
    @Test fun oToqueDoTimerNaoParaARadioPausada() {
        fun outro(vaiVoltar: Boolean, ha: Long = 20_000) = br.paulo.tvlauncher.listen.OuvirEstado.outroAppTocou(
            ativo = true, pausado = true, passageira = false, vaiVoltar = vaiVoltar, pausadoHaMs = ha, temSom = true)
        assertFalse(outro(vaiVoltar = true))
        assertTrue(outro(vaiVoltar = false))
        assertFalse(outro(vaiVoltar = false, ha = 500))
        assertTrue(fonte("AlarmeTocandoActivity.kt").contains("OuvirEstado.PAUSAR_E_VOLTAR"))
        assertTrue(fonte("AlarmeTocandoActivity.kt").contains("OuvirEstado.VOLTAR_SE_LIVRE"))
        // Toque na fila: a volta passa para a próxima tela em vez de tocar a rádio por cima dele.
        assertTrue(fonte("AlarmeTocandoActivity.kt").contains("fila.firstOrNull()?.putExtra(EXTRA_OUVIR_PAUSADO, true)"))
    }

    /** listen-7: um laço de texto da fala por episódio (A → B → A não começa o 2º). */
    @Test fun umLacoDeTextoPorEpisodio() {
        val src = fonte("OuvirTexto.kt")
        assertTrue(src.contains("if (!lacosTexto.add(chave)) return"))
        assertTrue(src.contains("lacosTexto.remove(chave)"))
    }

    /** listen-8: no jeito antigo, sair da Rádio para só o som dela (rádio ou ruído), não o podcast. */
    @Test fun sairDaRadioNaoParaOPodcast() {
        val src = fonte("RadioActivity.kt")
        assertFalse(src.contains("if (!continuarFora(this) && !descansou) OuvirServico.instancia?.parar()"))
        assertTrue(src.contains("(s.radio != null || s.ruido != null)) s.parar()"))
    }

    /** listen-10: a fita que sobrou no pendrive é apagada quando o serviço nasce. */
    @Test fun servicoApagaFitaVelha() {
        assertTrue(fonte("OuvirServico.kt").contains("AtrasoRadio.apagarSobras(this)"))
    }
}
