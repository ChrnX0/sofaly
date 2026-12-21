package br.paulo.tvlauncher

import br.paulo.tvlauncher.network.LgNetcast
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Energia com a TV apagada (caça de 04/12/2026). Os relógios que vivem no processo inteiro (um `object` com um Runnable
 * que se reagenda) seguem rodando a noite toda com a tela apagada: Activity parada solta os seus no onStop, eles não.
 * Cada um precisa ou olhar a tela (apagada = pausa ou passo longo) ou estar na lista abaixo com o motivo de seguir igual.
 */
class ScreenOffTickersTest {
    /** Relógios de processo que seguem com a tela apagada de propósito (arquivo -> motivo). */
    private val seguemDeProposito = mapOf(
        "TrailerTv.kt" to "2 s só enquanto o trailer do YouTube toca; acaba sozinho com a sessão",
        "UnifiCliente.kt" to "aparelho novo na rede precisa ser visto também com a TV apagada (o aviso espera a tela)",
        "Gatilhos.kt" to "1 conta por minuto, sem rede: eventos de hora das cenas e a internet que caiu",
        "RemoteWatch.kt" to "15 min, e só se o shell próprio já funcionou nesta TV",
        "SonoSuave.kt" to "a rampa do sono acaba sozinha (fração 1)",
        "CobrancaPlay.kt" to "6 h",
        // Os abaixo têm um `object` no arquivo, mas o relógio é de uma View ou Activity (solta ao sair).
        "SleepingClock.kt" to "relógio da View do descanso; para ao sair da janela",
        "Moldura.kt" to "legenda da moldura na tela",
        "CalibracaoActivity.kt" to "Activity que fecha sozinha quando o celular some",
        "MatrizAmostrasTv.kt" to "amostras do player, acaba sozinho",
        "FocusMemory.kt" to "até 30 tentativas de 100 ms ao reabrir uma tela; acaba sozinho",
    )

    private val olhaATela = Regex("""isInteractive|telaAcesa|ACTION_SCREEN_OFF|ScreenOn\.""")

    @Test fun relogioDeProcessoOlhaATelaOuTemMotivo() {
        val relogios = CodeSource.all().filter { f ->
            val t = f.readText()
            Regex("""postDelayed\(this\b""").containsMatchIn(t) && Regex("""(?m)^(internal |private )?object """).containsMatchIn(t)
        }.toList()
        assertTrue("achou os relógios de processo (${relogios.size})", relogios.size >= 10)
        val semMotivo = relogios.filter { !olhaATela.containsMatchIn(it.readText()) && it.name !in seguemDeProposito }.map { it.name }
        assertEquals("relógio de processo que roda igual com a tela apagada: olhe isInteractive ou ponha o motivo aqui",
            emptyList<String>(), semMotivo)
        // A lista não guarda arquivo que já não existe ou que passou a olhar a tela.
        val nomes = relogios.associateBy { it.name }
        for (n in seguemDeProposito.keys) {
            val f = nomes[n]
            assertTrue("$n saiu da lista de relógios: tire-o daqui", f != null)
            assertFalse("$n já olha a tela: tire-o daqui", olhaATela.containsMatchIn(f!!.readText()))
        }
    }

    @Test fun vigiaDoTetoNaoPerguntaALgDesligadaACada30s() {
        val longe = LgNetcast.VIGIA_TETO_LONGE_MS
        // Tela acesa: sempre (o passo curto de antes).
        assertTrue(LgNetcast.perguntarTetoAgora(telaAcesa = true, lgRespondeu = false, desdeUltimaMs = 30_000L))
        // Tela apagada, LG respondendo (outra entrada, videogame à noite): o teto continua valendo a cada 30 s.
        assertTrue(LgNetcast.perguntarTetoAgora(telaAcesa = false, lgRespondeu = true, desdeUltimaMs = 30_000L))
        // Tela apagada e LG muda: só de 5 em 5 min.
        assertFalse(LgNetcast.perguntarTetoAgora(telaAcesa = false, lgRespondeu = false, desdeUltimaMs = 30_000L))
        assertFalse(LgNetcast.perguntarTetoAgora(telaAcesa = false, lgRespondeu = false, desdeUltimaMs = longe - 1))
        assertTrue(LgNetcast.perguntarTetoAgora(telaAcesa = false, lgRespondeu = false, desdeUltimaMs = longe))
        assertTrue("nunca perguntou", LgNetcast.perguntarTetoAgora(telaAcesa = false, lgRespondeu = false, desdeUltimaMs = Long.MAX_VALUE))
        // Uma noite de 8 h com a LG desligada: de 960 perguntas para 96.
        var perguntas = 0; var ultima = Long.MIN_VALUE
        var t = 0L
        while (t < 8 * 3_600_000L) {
            val desde = if (ultima == Long.MIN_VALUE) Long.MAX_VALUE else t - ultima
            if (LgNetcast.perguntarTetoAgora(false, false, desde)) { perguntas++; ultima = t }
            t += LgNetcast.VIGIA_TETO_MS
        }
        assertEquals(96, perguntas)
    }

    @Test fun vigiaDoTetoUsaARegraEUmaPerguntaPorVez() {
        val f = CodeSource.file("HoraDormirTv.kt").readText()
        assertTrue(f.contains("LgNetcast.perguntarTetoAgora("))
        assertTrue("uma pergunta por vez", f.contains("perguntando.compareAndSet(false, true)") && f.contains("finally { perguntando.set(false) }"))
        assertTrue(f.contains("VIGIA_LG_MS = LgNetcast.VIGIA_TETO_MS"))
    }
}
