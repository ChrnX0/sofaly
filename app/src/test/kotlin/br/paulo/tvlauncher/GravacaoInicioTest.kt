package br.paulo.tvlauncher

import br.paulo.tvlauncher.player.Canal
import br.paulo.tvlauncher.player.GravacaoInicio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "Gravar 1 hora" fechava o player e voltava para a HOME sem erro registrado (caça 02/12/2026, v483661): o serviço de
 * gravação, no mesmo processo do player, relia o cache inteiro de canais. Causa mais provável (falta de memória ao reler
 * o cache, um Error que escaparia e derrubaria o ":player"), não confirmada na TV; queda nativa (FfExtrator/decoder em
 * gravando://) e o lmkd (LOW_MEMORY) também dão o mesmo sintoma, e o PlayerExits passa a registrar o motivo real.
 * Aqui: o canal vem da memória sem tocar no cache, e nenhuma falha do começo sobe.
 */
class GravacaoInicioTest {
    private fun canal(id: String, url: String = "http://lista.exemplo/live/u/s/$id.ts") = Canal(id, "Canal $id", 1, url = url)

    @Test fun canalPedidoPeloPlayerNaoLeOCache() {
        val variante = canal("x10", "http://lista.exemplo/live/u/s/11.ts")   // a variante HD que estava tocando
        var leuCache = false
        val c = GravacaoInicio.achar("x10", variante, { listOf(canal("x10")) }) { leuCache = true; listOf(canal("x10")) }
        assertSame("grava a variante que está tocando, não a representante", variante, c)
        assertFalse("o cache inteiro não pode ser relido no :player", leuCache)
    }

    @Test fun agendadaComOPlayerAbertoUsaAListaDaTela() {
        var leuCache = false
        val c = GravacaoInicio.achar("x20", null, { listOf(canal("x10"), canal("x20")) }) { leuCache = true; emptyList() }
        assertEquals("x20", c?.id)
        assertFalse(leuCache)
    }

    @Test fun semPlayerAbertoCaiNoCache() {
        val c = GravacaoInicio.achar("x30", null, null) { listOf(canal("x30")) }
        assertEquals("x30", c?.id)
        assertEquals("x40", GravacaoInicio.achar("x40", null, { emptyList() }) { listOf(canal("x40")) }?.id)
    }

    @Test fun pedidoDeOutroCanalNaoServe() {
        val c = GravacaoInicio.achar("x50", canal("x99"), null) { emptyList() }
        assertNull(c)
    }

    @Test fun faltaDeMemoriaNoComecoNaoDerrubaOProcesso() {
        var falha: Throwable? = null
        // Antes: catch (e: Exception) no serviço e no Fundo; um Error passava pelos dois e fechava o processo do player.
        GravacaoInicio.protegido({ throw OutOfMemoryError("Failed to allocate") }) { falha = it }
        assertTrue(falha is OutOfMemoryError)
        // E um erro no próprio aviso também não sobe.
        GravacaoInicio.protegido({ throw IllegalStateException("x") }) { throw OutOfMemoryError("de novo") }
    }

    @Test fun pedidoVelhoNaoServe() {
        assertTrue(GravacaoInicio.pedidoValido(1_000L, 1_000L))
        assertTrue(GravacaoInicio.pedidoValido(1_000L, 1_000L + GravacaoInicio.PEDIDO_VALE_MS))
        assertFalse("o serviço nunca pegou: o endereço com a senha não fica na memória",
            GravacaoInicio.pedidoValido(1_000L, 1_001L + GravacaoInicio.PEDIDO_VALE_MS))
        assertFalse("relógio que voltou não deixa o pedido valer para sempre", GravacaoInicio.pedidoValido(5_000L, 1_000L))
    }

    @Test fun falhaDepoisDoComecoSoltaASessao() {
        val s = CodeSource.file("GravacaoServico.kt").readText()
        val gravar = s.substring(s.indexOf("private fun gravar("))
        // O try tem de começar logo depois de "atual = s": antes, uma falha na trava/notificação/Gravador deixava a sessão presa.
        val depois = gravar.substring(gravar.indexOf("Gravacoes.atual = s"), gravar.indexOf("val r = try {"))
        assertFalse("nada que possa falhar entre 'atual = s' e o try", "travar()" in depois || "Gravador(" in depois ||
            "atualizarNotificacao" in depois || "escreverEstado" in depois)
        // E a limpeza da falha não depende de ler texto (alocar) antes de pedir o encerrar().
        val falha = s.substring(s.indexOf("}) { e ->"), s.indexOf("falhou: ${'$'}{e.javaClass"))
        assertFalse("getString na limpeza pode falhar sem memória", "getString(" in falha)
        assertTrue(falha.indexOf("encerrar()") < falha.indexOf("avisarQueNaoComecou"))
    }

    @Test fun oServicoUsaOComecoProtegidoEOCanalDaMemoria() {
        val s = CodeSource.file("GravacaoServico.kt").readText()
        assertTrue("o começo da gravação tem de passar pelo GravacaoInicio.protegido", "GravacaoInicio.protegido(" in s)
        assertTrue("o canal vem de Gravacoes.canalParaGravar (memória antes do cache)", "Gravacoes.canalParaGravar(" in s)
        assertFalse("reler o cache inteiro direto no serviço poderia estourar o heap do :player (causa provável, não confirmada)", "canaisDoCache" in s)
    }
    @Test fun saidasCedoDoComecoAvisamATela() {
        // Revisão 02/12/2026: fim no passado, outra gravação começando ou outro canal gravando saíam sem avisar, e a tela
        // esperava os 20 s parada (com outro canal gravando, a rede de segurança nem a soltava).
        val s = CodeSource.file("GravacaoServico.kt").readText()
        val comecar = s.substring(s.indexOf("private fun comecar("), s.indexOf("Fundo.rodar(\"gravacao\")"))
        val ja = comecar.substring(comecar.indexOf("if (ja != null)"), comecar.indexOf("if (fim <= "))
        assertTrue("outro canal gravando", "avisarQueNaoComecou(canalId, getString(R.string.grv_ocupado" in ja)
        val passado = comecar.substring(comecar.indexOf("if (fim <= "), comecar.indexOf("compareAndSet"))
        assertTrue("fim no passado", "avisarQueNaoComecou(canalId" in passado)
        val ocupado = comecar.substring(comecar.indexOf("compareAndSet"), comecar.indexOf("comecando = canalId"))
        assertTrue("outra gravação começando", "avisarQueNaoComecou(canalId" in ocupado)
    }

    @Test fun aTelaFechadaSoltaOCanalEntregue() {
        // onDestroy cancela a rede de segurança dos 20 s (removeCallbacksAndMessages): o pedido sai antes dela.
        val s = CodeSource.file("PlayerActivity.kt").readText()
        val destroy = s.substring(s.indexOf("override fun onDestroy()"))
        val esquece = destroy.indexOf("Gravacoes.esquecerPedido(")
        assertTrue(esquece in 0 until destroy.indexOf("tela.removeCallbacksAndMessages(null)"))
    }
}
