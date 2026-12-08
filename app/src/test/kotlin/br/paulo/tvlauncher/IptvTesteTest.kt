package br.paulo.tvlauncher

import br.paulo.tvlauncher.player.IptvTeste
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Diagnóstico `iptv_teste` (07/12/2026): .ts e .m3u8, só código, host e tempo, nunca usuário, senha nem endereço. */
class IptvTesteTest {
    private val url = "http://painel.exemplo.invalid:8080/live/usuarioX/segredoY/4321.ts"

    @Test fun xtreamTestaTsEM3u8UmPedidoDeCada() {
        val e = IptvTeste.enderecos(url)
        assertEquals(listOf("ts", "m3u8"), e.map { it.first })
        assertTrue(e[0].second.endsWith("/4321.ts"))
        assertTrue(e[1].second.endsWith("/4321.m3u8"))
    }

    @Test fun listaQueNaoEXtreamTestaSoOEnderecoDoCanal() {
        val e = IptvTeste.enderecos("http://cdn.exemplo.invalid/canal.m3u8")
        assertEquals(1, e.size)
    }

    @Test fun alinhaNaoTemUsuarioSenhaNemEndereco() {
        val l = IptvTeste.linha(IptvTeste.Resultado("ts", 403, IptvTeste.hostDe(url), 215, null))
        assertEquals("ts: HTTP 403, host painel.exemplo.invalid, 215 ms", l)
        for (segredo in listOf("usuarioX", "segredoY", "4321", "http", "/live/")) assertFalse(segredo, l.contains(segredo))
        val sem = IptvTeste.linha(IptvTeste.Resultado("m3u8", null, "painel.exemplo.invalid", 8001, "SocketTimeoutException"))
        assertEquals("m3u8: sem resposta (SocketTimeoutException), host painel.exemplo.invalid, 8001 ms", sem)
    }

    @Test fun oCodigoNaoLeNemLogaOEndereco() {
        val f = CodeSource.file("IptvTeste.kt").readText()
        assertFalse("a exceção entra só pelo nome da classe", f.contains("e.message"))
        assertTrue(f.contains("e.javaClass.simpleName"))
        assertFalse("o log não leva a URL", Regex("""Log\.[a-z]\(TAG,[^\n]*(\burl\b|\bu\b)""").containsMatchIn(f))
    }

    @Test fun inicioDoCorpo_dizSePlaylistTsOuOutro_semTextoDoCorpo() {
        assertEquals("playlist (23 45 58 54 4d 33 55 0a)", IptvTeste.inicioDe("#EXTM3U\nhttp://u:p@x".toByteArray()))
        assertEquals("mpegts (47 40 11 10)", IptvTeste.inicioDe(byteArrayOf(0x47, 0x40, 0x11, 0x10)))
        assertTrue(IptvTeste.inicioDe("<html>".toByteArray())!!.startsWith("outro"))
        assertEquals("vazio", IptvTeste.inicioDe(ByteArray(0)))
        assertEquals("leitura falhou", IptvTeste.inicioDe(null))
        assertEquals("application/vnd.apple.mpegurl", IptvTeste.tipoDe("Application/vnd.apple.mpegurl; charset=utf-8"))
        val l = IptvTeste.linha(IptvTeste.Resultado("m3u8", 200, "h.exemplo", 5, null, "video/mp2t", "mpegts (47 40)"))
        assertEquals("m3u8: HTTP 200, host h.exemplo, 5 ms, tipo video/mp2t, início mpegts (47 40)", l)
    }

    @Test fun outrosAgentes_repeteSoOM3u8ComUserAgentDeOutroPlayer() {
        val base = listOf("ts" to "http://h.exemplo/a.ts", "m3u8" to "http://h.exemplo/a.m3u8")
        val extra = IptvTeste.outrosAgentes(base)
        assertEquals(1, extra.size)
        assertEquals("http://h.exemplo/a.m3u8", extra[0].second)
        assertTrue(extra[0].third!!.startsWith("VLC/"))
        assertTrue(IptvTeste.outrosAgentes(listOf("ts" to "http://h.exemplo/a.ts")).isEmpty())
    }
}
